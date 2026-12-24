package com.twoofus.app

import android.annotation.SuppressLint
import android.app.*
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.os.BatteryManager
import com.google.firebase.firestore.ListenerRegistration
import android.util.Base64
import androidx.core.graphics.drawable.toBitmap
import java.io.ByteArrayOutputStream
import android.os.*
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.google.android.gms.location.*
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import java.time.LocalDate

private const val TICK_SECONDS = 30L

/** Runs only while the owner of this phone has sharing turned on, with a notification showing. */
class ShareService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private val location by lazy { LocationServices.getFusedLocationProviderClient(this) }
    private var startedAt = 0L
    private var here: String? = null
    private var knownPlaces: Map<String, Pair<Double, Double>>? = null
    private var lastTick = 0L
    private val sentIcons = mutableSetOf<String>()
    private var pairListener: ListenerRegistration? = null
    private var partnerListener: ListenerRegistration? = null

    private fun me() = FirebaseAuth.getInstance().currentUser?.uid
        ?.let { FirebaseFirestore.getInstance().collection("users").document(it) }

    private val onLocation = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            val spot = result.lastLocation ?: return
            me()?.set(mapOf("lat" to spot.latitude, "lng" to spot.longitude), SetOptions.merge())
            // a rough fix could report leaving a place while the phone hasn't moved
            if (spot.hasAccuracy() && spot.accuracy <= 100f) checkPlaces(spot.latitude, spot.longitude)
        }
    }

    private fun checkPlaces(lat: Double, lng: Double) {
        val doc = me() ?: return
        val places = Places.all(this)
        val distances = places.mapValues { (_, at) ->
            val out = FloatArray(1)
            android.location.Location.distanceBetween(lat, lng, at.first, at.second, out)
            out[0]
        }
        // arrive within 150 m, but only leave beyond 250 m, so the edge doesn't flicker
        val stayed = here?.takeIf { (distances[it] ?: Float.MAX_VALUE) <= 250f }
        val now = stayed ?: distances.filterValues { it <= 150f }.minByOrNull { it.value }?.key
        // the first fix, or an edited list of places, is not an arrival
        val silent = places != knownPlaces
        knownPlaces = places
        val before = here
        here = now
        if (silent) {
            doc.set(mapOf("place" to (now ?: FieldValue.delete())), SetOptions.merge())
        } else if (now != before) {
            doc.set(mapOf(
                "place" to (now ?: FieldValue.delete()),
                "placeEvent" to mapOf(
                    "place" to (now ?: before),
                    "type" to if (now != null) "arrived" else "left",
                    "at" to System.currentTimeMillis()),
            ), SetOptions.merge())
        }
    }

    private val tick = object : Runnable {
        override fun run() {
            upload()
            handler.postDelayed(this, TICK_SECONDS * 1000)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    @SuppressLint("MissingPermission")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "stop") {
            stopSharing()
            return START_NOT_STICKY
        }
        if (startedAt != 0L) return START_NOT_STICKY
        startedAt = System.currentTimeMillis()

        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel("share", "Sharing status", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 0,
            Intent(this, ShareService::class.java).setAction("stop"), PendingIntent.FLAG_IMMUTABLE)
        val note = NotificationCompat.Builder(this, "share")
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle("Two of Us is sharing")
            .setContentText("Your partner can see your location and apps.")
            .setOngoing(true)
            .addAction(0, "Stop sharing", stop)
            .build()
        ServiceCompat.startForeground(this, 1, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)

        me()?.set(mapOf("sharing" to true), SetOptions.merge())
        location.requestLocationUpdates(
            LocationRequest.Builder(Priority.PRIORITY_BALANCED_POWER_ACCURACY, 60_000L).build(),
            onLocation, Looper.getMainLooper())
        handler.post(tick)
        watchPartner()
        return START_NOT_STICKY
    }

    private fun upload() {
        val doc = me() ?: return
        val now = System.currentTimeMillis()
        val current = currentApp(now)
        val name = current?.let { label(it.first) }
        // "since" never goes back before sharing was switched on, so paused time stays private
        val battery = getSystemService(BatteryManager::class.java)
        doc.set(mapOf(
            "battery" to battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY),
            "charging" to battery.isCharging,
            "app" to name,
            "since" to current?.let { maxOf(it.second, startedAt) },
            "updated" to now,
        ), SetOptions.merge())

        val seconds = if (lastTick == 0L) 0L else minOf((now - lastTick) / 1000, TICK_SECONDS * 2)
        lastTick = now
        if (name != null && seconds > 0) {
            // each app's icon is sent once, so the partner's phone can show it
            if (name !in sentIcons) icon(current.first)?.let {
                sentIcons.add(name)
                doc.collection("days").document("icons")
                    .set(mapOf("icons" to mapOf(name to it)), SetOptions.merge())
            }
            doc.collection("days").document(LocalDate.now().toString())
                .set(mapOf("apps" to mapOf(name to FieldValue.increment(seconds))), SetOptions.merge())
        }
    }

    /** Package on screen and the time it was opened, or null if the screen is off. */
    private fun currentApp(now: Long): Pair<String, Long>? {
        val usage = getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val events = usage.queryEvents(now - 6 * 60 * 60 * 1000, now)
        val e = UsageEvents.Event()
        var app: String? = null
        var since = 0L
        var screenOn = true
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            when (e.eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED -> if (e.packageName != app) {
                    app = e.packageName
                    since = e.timeStamp
                }
                UsageEvents.Event.SCREEN_NON_INTERACTIVE -> screenOn = false
                UsageEvents.Event.SCREEN_INTERACTIVE -> {
                    screenOn = true
                    since = e.timeStamp
                }
            }
        }
        val found = app ?: return null
        return if (screenOn) found to since else null
    }

    private fun label(pkg: String): String = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (e: Exception) {
        // no readable name: show the last part of the package name instead
        pkg.substringAfterLast('.').replaceFirstChar { it.uppercase() }
    }

    private fun icon(pkg: String): String? = try {
        val out = ByteArrayOutputStream()
        @Suppress("DEPRECATION")
        packageManager.getApplicationIcon(pkg).toBitmap(48, 48).compress(Bitmap.CompressFormat.WEBP, 80, out)
        Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    } catch (e: Exception) {
        null
    }

    /** Notifies this phone when the partner checks in or sends an SOS. */
    private fun watchPartner() {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        val db = FirebaseFirestore.getInstance()
        me()?.get()?.addOnSuccessListener { mine ->
            val code = mine.getString("pair") ?: return@addOnSuccessListener
            if (startedAt == 0L) return@addOnSuccessListener
            pairListener?.remove()
            pairListener = db.collection("pairs").document(code).addSnapshotListener { pair, _ ->
                val partner = (pair?.get("members") as? List<*>)?.filterIsInstance<String>()
                    ?.firstOrNull { it != uid } ?: return@addSnapshotListener
                partnerListener?.remove()
                partnerListener = db.collection("users").document(partner).addSnapshotListener { s, _ ->
                    s?.data?.let {
                        showAlert(it)
                        showPlace(it)
                    }
                }
            }
        }
    }

    private fun showAlert(partner: Map<String, Any>) {
        val alert = partner["alert"] as? Map<*, *> ?: return
        val at = alert["at"] as? Long ?: return
        val seen = getSharedPreferences("alerts", Context.MODE_PRIVATE)
        if (at <= seen.getLong("last", 0L) || System.currentTimeMillis() - at > ALERT_MILLIS) return
        seen.edit().putLong("last", at).apply()

        val sos = alert["type"] == "sos"
        val who = partner["name"] as? String ?: "Your partner"
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel("alerts", "Check-ins and SOS", NotificationManager.IMPORTANCE_HIGH))
        val open = PendingIntent.getActivity(this, 1,
            Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        manager.notify(2, NotificationCompat.Builder(this, "alerts")
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle(if (sos) "SOS from $who" else "$who checked in")
            .setContentText(if (sos) "Open the app to see where they are." else "I'm okay.")
            .setContentIntent(open)
            .setAutoCancel(true)
            .build())
    }

    private fun showPlace(partner: Map<String, Any>) {
        val event = partner["placeEvent"] as? Map<*, *> ?: return
        val at = event["at"] as? Long ?: return
        val seen = getSharedPreferences("alerts", Context.MODE_PRIVATE)
        if (at <= seen.getLong("lastPlace", 0L) || System.currentTimeMillis() - at > ALERT_MILLIS) return
        seen.edit().putLong("lastPlace", at).apply()

        val who = partner["name"] as? String ?: "Your partner"
        val verb = if (event["type"] == "arrived") "arrived at" else "left"
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel("places", "Place alerts", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(this, 1,
            Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        manager.notify(3, NotificationCompat.Builder(this, "places")
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle("$who $verb ${event["place"]}")
            .setContentIntent(open)
            .setAutoCancel(true)
            .build())
    }

    private fun stopWatching() {
        pairListener?.remove()
        partnerListener?.remove()
        pairListener = null
        partnerListener = null
    }

    private fun stopSharing() {
        stopWatching()
        handler.removeCallbacks(tick)
        location.removeLocationUpdates(onLocation)
        // erase the live details so the partner can't see the last position
        me()?.set(mapOf(
            "sharing" to false,
            "lat" to FieldValue.delete(), "lng" to FieldValue.delete(),
            "app" to FieldValue.delete(), "since" to FieldValue.delete(),
            "battery" to FieldValue.delete(), "charging" to FieldValue.delete(),
            "alert" to FieldValue.delete(),
            "place" to FieldValue.delete(), "placeEvent" to FieldValue.delete(),
        ), SetOptions.merge())
        startedAt = 0L
        here = null
        knownPlaces = null
        lastTick = 0L
        sentIcons.clear()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        stopWatching()
        handler.removeCallbacks(tick)
        location.removeLocationUpdates(onLocation)
        super.onDestroy()
    }
}
