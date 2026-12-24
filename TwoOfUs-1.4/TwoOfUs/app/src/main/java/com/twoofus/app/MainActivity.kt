package com.twoofus.app

import android.Manifest
import android.app.AppOpsManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Bundle
import android.os.Process
import android.provider.Settings
import android.util.Base64
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.*
import org.osmdroid.config.Configuration
import java.io.ByteArrayOutputStream
import java.time.LocalDate

private val db get() = FirebaseFirestore.getInstance()
private val uid get() = FirebaseAuth.getInstance().currentUser!!.uid
private fun user(id: String) = db.collection("users").document(id)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Configuration.getInstance().userAgentValue = packageName
        setContent {
            AppFrame {
                var signedIn by remember { mutableStateOf(FirebaseAuth.getInstance().currentUser != null) }
                LaunchedEffect(Unit) {
                    if (!signedIn) FirebaseAuth.getInstance().signInAnonymously()
                        .addOnSuccessListener { signedIn = true }
                        .addOnFailureListener { toast(it.message) }
                }
                if (signedIn) Home() else Text("Connecting…")
            }
        }
    }

    private fun toast(text: String?) = Toast.makeText(this, text ?: "Something went wrong", Toast.LENGTH_LONG).show()

    @Composable
    private fun Home() {
        var mine by remember { mutableStateOf<Map<String, Any>>(emptyMap()) }
        DisposableEffect(Unit) {
            val l = user(uid).addSnapshotListener { s, _ -> mine = s?.data ?: emptyMap() }
            onDispose { l.remove() }
        }
        val code = mine["pair"] as? String
        var members by remember { mutableStateOf<List<String>>(emptyList()) }
        DisposableEffect(code) {
            val l = code?.let { c ->
                db.collection("pairs").document(c).addSnapshotListener { s, _ ->
                    members = (s?.get("members") as? List<*>)?.filterIsInstance<String>() ?: emptyList()
                    if (s != null && !s.exists() && !s.metadata.isFromCache && !s.metadata.hasPendingWrites()) {
                        startService(Intent(this@MainActivity, ShareService::class.java).setAction("stop"))
                        user(uid).set(mapOf("pair" to FieldValue.delete()), SetOptions.merge())
                    }
                }
            }
            onDispose { l?.remove() }
        }
        val partnerId = members.firstOrNull { it != uid }

        Profile(mine)
        if (code == null) {
            Pairing()
            return
        }
        if (partnerId == null) {
            WaitingView(code) { unpair(code) }
            return
        }

        var partner by remember { mutableStateOf<Map<String, Any>>(emptyMap()) }
        DisposableEffect(partnerId) {
            val l = user(partnerId).addSnapshotListener { s, _ -> partner = s?.data ?: emptyMap() }
            onDispose { l.remove() }
        }

        SharingSwitch(mine["sharing"] == true)
        AlertButtons(mine["sharing"] == true) { type ->
            user(uid).set(mapOf("alert" to mapOf("type" to type, "at" to System.currentTimeMillis())), SetOptions.merge())
            toast(if (type == "sos") "SOS sent" else "Check-in sent")
        }
        PersonCard(mine, "You")
        PersonCard(partner, "Your partner")
        Locations(listOf(mine, partner))
        MyPlaces(mine)
        AppTime(mine, partnerId, partner)
        TextButton(onClick = { unpair(code) }) { Text("Unpair") }
    }

    @Composable
    private fun Profile(mine: Map<String, Any>) {
        val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
            if (uri != null) user(uid).set(mapOf("photo" to shrink(uri)), SetOptions.merge())
        }
        ProfileView(
            savedName = mine["name"] as? String ?: "",
            onSave = { user(uid).set(mapOf("name" to it), SetOptions.merge()) },
            onPhoto = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
        )
    }

    private fun shrink(uri: Uri): String {
        val image = ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, uri)) { d, info, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val scale = 160f / maxOf(info.size.width, info.size.height)
            d.setTargetSize((info.size.width * scale).toInt(), (info.size.height * scale).toInt())
        }
        val out = ByteArrayOutputStream()
        image.compress(Bitmap.CompressFormat.JPEG, 80, out)
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    @Composable
    private fun Pairing() {
        PairingView(
            onCreate = {
                val code = (1..8).map { "ABCDEFGHJKLMNPQRSTUVWXYZ23456789".random(kotlin.random.Random(java.security.SecureRandom().nextLong())) }.joinToString("")
                db.batch()
                    .set(db.collection("pairs").document(code), mapOf("members" to listOf(uid)))
                    .set(user(uid), mapOf("pair" to code), SetOptions.merge())
                    .commit()
                    .addOnFailureListener { toast(it.message) }
            },
            onConnect = { entered ->
                val ref = db.collection("pairs").document(entered)
                ref.get().addOnSuccessListener { s ->
                    val owner = (s.get("members") as? List<*>)?.singleOrNull() as? String
                    if (owner == null) toast("That code isn't available")
                    else db.batch()
                        .update(ref, "members", listOf(owner, uid))
                        .set(user(uid), mapOf("pair" to entered), SetOptions.merge())
                        .commit()
                        .addOnFailureListener { toast(it.message) }
                }.addOnFailureListener { toast(it.message) }
            },
        )
    }

    private fun unpair(code: String) {
        startService(Intent(this, ShareService::class.java).setAction("stop"))
        db.collection("pairs").document(code).delete()
        user(uid).set(mapOf("pair" to FieldValue.delete()), SetOptions.merge())
    }

    private fun hasUsageAccess() = getSystemService(AppOpsManager::class.java)
        .unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), packageName) == AppOpsManager.MODE_ALLOWED

    @Composable
    private fun SharingSwitch(on: Boolean) {
        val context = LocalContext.current
        val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {}
        SharingRow(on) { wanted ->
            val service = Intent(context, ShareService::class.java)
            val located = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
            val notifies = getSystemService(android.app.NotificationManager::class.java).areNotificationsEnabled()
            when {
                !wanted -> startService(service.setAction("stop"))
                !located || !notifies -> {
                    toast("Allow location and notifications, then switch on again")
                    ask.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION, "android.permission.POST_NOTIFICATIONS"))
                }
                !hasUsageAccess() -> {
                    toast("Allow usage access for Two of Us, then switch on again")
                    startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
                }
                else -> startForegroundService(service)
            }
        }
    }

    @Composable
    private fun MyPlaces(mine: Map<String, Any>) {
        var names by remember { mutableStateOf(Places.all(this).keys.sorted()) }
        val lat = mine["lat"] as? Double
        val lng = mine["lng"] as? Double
        PlacesView(
            names = names,
            canSave = mine["sharing"] == true && lat != null && lng != null,
            onSave = { name ->
                if (lat != null && lng != null) Places.save(this, name, lat, lng)
                names = Places.all(this).keys.sorted()
            },
            onRemove = {
                Places.remove(this, it)
                names = Places.all(this).keys.sorted()
            },
        )
    }

    @Composable
    private fun AppTime(mine: Map<String, Any>, partnerId: String, partner: Map<String, Any>) {
        var showPartner by remember { mutableStateOf(true) }
        var days by remember { mutableIntStateOf(1) }
        var totals by remember { mutableStateOf<List<Pair<String, Long>>>(emptyList()) }
        var icons by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
        val id = if (showPartner) partnerId else uid
        val hidden = showPartner && partner["sharing"] != true

        DisposableEffect(id, days, hidden) {
            totals = emptyList()
            icons = emptyMap()
            val first = LocalDate.now().minusDays(days - 1L).toString()
            val l = if (hidden) null else user(id).collection("days")
                .whereGreaterThanOrEqualTo(FieldPath.documentId(), first)
                .addSnapshotListener { s, _ ->
                    val sum = mutableMapOf<String, Long>()
                    s?.documents?.forEach { d ->
                        (d.get("icons") as? Map<*, *>)?.let { found ->
                            icons = found.entries.associate { it.key.toString() to it.value.toString() }
                        }
                        (d.get("apps") as? Map<*, *>)?.forEach { (app, secs) ->
                            sum.merge(app.toString(), (secs as Number).toLong(), Long::plus)
                        }
                    }
                    totals = sum.toList().sortedByDescending { it.second }
                }
            onDispose { l?.remove() }
        }

        AppTimeView(
            partnerName = partner["name"] as? String ?: "Partner",
            myName = mine["name"] as? String ?: "Me",
            showPartner = showPartner,
            onShowPartner = { showPartner = it },
            days = days,
            onDays = { days = it },
            hidden = hidden,
            totals = totals,
            icons = icons,
        )
    }
}
