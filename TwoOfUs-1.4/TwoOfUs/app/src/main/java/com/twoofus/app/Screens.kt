package com.twoofus.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.location.Location
import android.util.Base64
import android.view.MotionEvent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker

// Screen layouts only: no Firebase here, so Android Studio can preview them.

private val Rose = Color(0xFFD94F78)
private val Indigo = Color(0xFF5561C9)
private val Green = Color(0xFF23A96B)
private val Red = Color(0xFFC62828)

/** How long a check-in or SOS stays on screen. */
const val ALERT_MILLIS = 60 * 60_000L

private val Palette = lightColorScheme(
    primary = Rose, onPrimary = Color.White,
    primaryContainer = Color(0xFFFFD9E3), onPrimaryContainer = Color(0xFF3F0019),
    secondaryContainer = Color(0xFFFFD9E3), onSecondaryContainer = Color(0xFF3F0019),
    background = Color(0xFFFFF5F7), surface = Color(0xFFFFF5F7),
    surfaceVariant = Color(0xFFF6E6EB), onSurface = Color(0xFF2B1B22),
    onSurfaceVariant = Color(0xFF75616A),
)

@Composable
fun AppFrame(content: @Composable ColumnScope.() -> Unit) {
    MaterialTheme(colorScheme = Palette) {
        Surface(Modifier.fillMaxSize(), color = Palette.background) {
            Column(
                Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Box(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
                        .background(Brush.linearGradient(listOf(Rose, Indigo))).padding(20.dp),
                ) {
                    Column {
                        Text("Two of Us ♥", style = MaterialTheme.typography.headlineMedium,
                            color = Color.White, fontWeight = FontWeight.Bold)
                        Text("Close, even when apart", color = Color.White.copy(alpha = 0.85f))
                    }
                }
                content()
            }
        }
    }
}

@Composable
private fun Panel(content: @Composable ColumnScope.() -> Unit) {
    Card(
        Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}

private fun photoOf(data: Map<String, Any>): Bitmap? = (data["photo"] as? String)?.let {
    val bytes = Base64.decode(it, Base64.NO_WRAP)
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
}

@Composable
fun ProfileView(savedName: String, onSave: (String) -> Unit, onPhoto: () -> Unit) {
    var editing by remember { mutableStateOf(false) }
    var name by remember(savedName) { mutableStateOf(savedName) }
    TextButton(onClick = { editing = !editing }) { Text(if (editing) "Close profile" else "Edit my profile") }
    if (editing) {
        Panel {
            OutlinedTextField(name, { name = it.take(30) }, Modifier.fillMaxWidth(), label = { Text("My name") })
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { onSave(name.trim()); editing = false }) { Text("Save") }
                OutlinedButton(onClick = onPhoto) { Text("Choose photo") }
            }
        }
    }
}

@Composable
fun PairingView(onCreate: () -> Unit, onConnect: (String) -> Unit) {
    var entered by remember { mutableStateOf("") }
    Panel {
        Text("Connect with your partner", style = MaterialTheme.typography.titleLarge)
        Button(onClick = onCreate, Modifier.fillMaxWidth()) { Text("Create a pairing code") }
        OutlinedTextField(entered, { entered = it.uppercase().filter(Char::isLetterOrDigit).take(8) },
            Modifier.fillMaxWidth(), label = { Text("Or enter your partner's code") })
        Button(enabled = entered.length == 8, onClick = { onConnect(entered) }, modifier = Modifier.fillMaxWidth()) {
            Text("Connect")
        }
    }
}

@Composable
fun WaitingView(code: String, onCancel: () -> Unit) {
    Panel {
        Text("Give your partner this code")
        Text(code, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold, color = Rose)
        TextButton(onClick = onCancel) { Text("Cancel") }
    }
}

@Composable
fun SharingRow(on: Boolean, onChange: (Boolean) -> Unit) {
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(if (on) "I am sharing" else "My sharing is off", style = MaterialTheme.typography.titleMedium)
                Text("Location and app use", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = on, onCheckedChange = onChange)
        }
    }
}

@Composable
fun AlertButtons(sharing: Boolean, onSend: (String) -> Unit) {
    var confirming by remember { mutableStateOf(false) }
    Panel {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { onSend("ok") }, Modifier.weight(1f), enabled = sharing) { Text("I'm okay") }
            Button(onClick = { confirming = true }, Modifier.weight(1f), enabled = sharing,
                colors = ButtonDefaults.buttonColors(containerColor = Red)) { Text("SOS") }
        }
        Text(if (sharing) "This is not an emergency service. In danger, call 999 or 995."
            else "Turn on sharing to send a check-in or SOS.", style = MaterialTheme.typography.bodySmall)
    }
    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text("Send SOS?") },
            text = { Text("Your partner will be alerted if their sharing is on.") },
            confirmButton = { TextButton(onClick = { confirming = false; onSend("sos") }) { Text("Send") } },
            dismissButton = { TextButton(onClick = { confirming = false }) { Text("Cancel") } },
        )
    }
}

@Composable
fun PersonCard(data: Map<String, Any>, fallback: String) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(15_000); now = System.currentTimeMillis() } }
    val photo = remember(data["photo"]) { photoOf(data)?.asImageBitmap() }
    val name = data["name"] as? String ?: fallback
    val updated = data["updated"] as? Long ?: 0L
    val app = data["app"] as? String
    val since = data["since"] as? Long
    val live = data["sharing"] == true && now - updated <= 3 * 60_000

    Panel {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            if (photo != null) {
                Image(photo, null, Modifier.size(58.dp).clip(CircleShape), contentScale = ContentScale.Crop)
            } else {
                Box(Modifier.size(58.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center) {
                    Text(name.take(1).uppercase(), style = MaterialTheme.typography.headlineSmall)
                }
            }
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(when {
                    data["sharing"] != true -> "Sharing is off"
                    !live -> "Not updating right now"
                    app == null || since == null -> "Screen is off"
                    else -> "Using $app for ${duration((now - since) / 1000)}"
                })
                val place = data["place"] as? String
                if (live && place != null) Text("At $place")
                val battery = data["battery"] as? Long
                if (live && battery != null) {
                    Text("Battery $battery%" + if (data["charging"] == true) ", charging" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (battery <= 15) Red else MaterialTheme.colorScheme.onSurfaceVariant)
                }
                val alert = data["alert"] as? Map<*, *>
                val at = alert?.get("at") as? Long
                if (data["sharing"] == true && at != null && now - at <= ALERT_MILLIS) {
                    val sos = alert?.get("type") == "sos"
                    Text((if (sos) "SOS sent " else "Checked in ") + ago((now - at) / 1000),
                        fontWeight = FontWeight.Bold, color = if (sos) Red else Green)
                }
            }
            Box(Modifier.size(12.dp).clip(CircleShape).background(if (live) Green else Color(0xFFBDB0B5)))
        }
    }
}

/** A round profile picture (or initial) with a coloured ring and a pointer underneath. */
private fun pinBitmap(data: Map<String, Any>, name: String, ring: Int, density: Float): Bitmap {
    val width = (56 * density).toInt()
    val height = (66 * density).toInt()
    val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(out)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    val centre = width / 2f
    val inner = centre - 4 * density

    paint.color = ring
    canvas.drawCircle(centre, centre, centre, paint)
    canvas.drawPath(Path().apply {
        moveTo(centre - 10 * density, width - 5 * density)
        lineTo(centre, height.toFloat())
        lineTo(centre + 10 * density, width - 5 * density)
        close()
    }, paint)

    val photo = photoOf(data)
    if (photo != null) {
        canvas.save()
        canvas.clipPath(Path().apply { addCircle(centre, centre, inner, Path.Direction.CW) })
        val side = minOf(photo.width, photo.height)
        val left = (photo.width - side) / 2
        val top = (photo.height - side) / 2
        canvas.drawBitmap(photo, Rect(left, top, left + side, top + side),
            android.graphics.RectF(centre - inner, centre - inner, centre + inner, centre + inner), paint)
        canvas.restore()
    } else {
        paint.color = android.graphics.Color.WHITE
        canvas.drawCircle(centre, centre, inner, paint)
        paint.color = ring
        paint.textSize = 24 * density
        paint.textAlign = Paint.Align.CENTER
        paint.typeface = Typeface.DEFAULT_BOLD
        canvas.drawText(name.take(1).uppercase(), centre, centre - (paint.ascent() + paint.descent()) / 2, paint)
    }
    return out
}

private fun spotOf(data: Map<String, Any>): GeoPoint? {
    val lat = data["lat"] as? Double
    val lng = data["lng"] as? Double
    return if (data["sharing"] == true && lat != null && lng != null) GeoPoint(lat, lng) else null
}

private fun metresBetween(a: GeoPoint, b: GeoPoint): Float {
    val out = FloatArray(1)
    Location.distanceBetween(a.latitude, a.longitude, b.latitude, b.longitude, out)
    return out[0]
}

/** Moves the map so that everyone who is sharing is on screen. */
private fun showEveryone(map: MapView, spots: List<GeoPoint>) {
    if (spots.isEmpty()) return
    map.post {
        if (spots.size > 1 && metresBetween(spots[0], spots[1]) > 200) {
            map.zoomToBoundingBox(BoundingBox.fromGeoPoints(spots), false, (64 * map.resources.displayMetrics.density).toInt())
        } else {
            map.controller.setZoom(17.0)
            map.controller.setCenter(GeoPoint(spots.map { it.latitude }.average(), spots.map { it.longitude }.average()))
        }
    }
}

@Composable
fun Locations(people: List<Map<String, Any>>) {
    val shape = Modifier.fillMaxWidth().height(340.dp).clip(RoundedCornerShape(16.dp))
    val names = people.mapIndexed { i, p -> p["name"] as? String ?: if (i == 0) "You" else "Partner" }
    val spots = people.map(::spotOf)
    val found = spots.filterNotNull()

    Panel {
        Text("Where we are", style = MaterialTheme.typography.titleLarge)
        if (found.size == 2) {
            val metres = metresBetween(found[0], found[1])
            Text(if (metres < 1000) "${metres.toInt()} m apart" else "%.1f km apart".format(metres / 1000),
                color = Rose, fontWeight = FontWeight.Bold)
        } else {
            val missing = names.filterIndexed { i, _ -> spots[i] == null }.joinToString(" and ")
            Text("Waiting for $missing to share a location", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        if (LocalInspectionMode.current) {
            Box(shape.background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
                Text("Map placeholder: ${found.size} pins")
            }
        } else {
            val density = LocalContext.current.resources.displayMetrics.density
            var framed by remember { mutableIntStateOf(0) }
            var mapView by remember { mutableStateOf<MapView?>(null) }
            AndroidView(
                modifier = shape,
                factory = {
                    MapView(it).apply {
                        setMultiTouchControls(true)
                        controller.setZoom(15.0)
                        // stop the page from scrolling while a finger is on the map
                        setOnTouchListener { view, event ->
                            if (event.action == MotionEvent.ACTION_DOWN) view.parent.requestDisallowInterceptTouchEvent(true)
                            false
                        }
                        mapView = this
                    }
                },
                update = { map ->
                    map.overlays.clear()
                    spots.forEachIndexed { i, spot ->
                        if (spot == null) return@forEachIndexed
                        val pin = Marker(map)
                        pin.position = spot
                        pin.title = names[i]
                        val ring = (if (i == 0) Indigo else Rose)
                        pin.icon = BitmapDrawable(map.resources, pinBitmap(people[i], names[i],
                            android.graphics.Color.rgb(ring.red, ring.green, ring.blue), density))
                        pin.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                        map.overlays.add(pin)
                    }
                    // re-frame when a new person appears, then leave the user's panning alone
                    if (found.size > framed) showEveryone(map, found)
                    framed = found.size
                    map.invalidate()
                },
            )
            OutlinedButton(onClick = { mapView?.let { showEveryone(it, found) } }, enabled = found.isNotEmpty()) {
                Text("Show both of us")
            }
        }
        Text("Map data © OpenStreetMap contributors", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
fun PlacesView(names: List<String>, canSave: Boolean, onSave: (String) -> Unit, onRemove: (String) -> Unit) {
    var name by remember { mutableStateOf("") }
    Panel {
        Text("My places", style = MaterialTheme.typography.titleLarge)
        Text("Your partner is told when you arrive at or leave these.", style = MaterialTheme.typography.bodySmall)
        names.forEach { place ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(place, Modifier.weight(1f))
                TextButton(onClick = { onRemove(place) }) { Text("Remove") }
            }
        }
        OutlinedTextField(name, { name = it.take(20) }, Modifier.fillMaxWidth(),
            label = { Text("Name, such as Home") })
        Button(enabled = canSave && name.isNotBlank(), onClick = { onSave(name.trim()); name = "" }) {
            Text("Save where I am now")
        }
        if (!canSave) Text("Turn on sharing to save a place.", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
fun AppTimeView(
    partnerName: String,
    myName: String,
    showPartner: Boolean,
    onShowPartner: (Boolean) -> Unit,
    days: Int,
    onDays: (Int) -> Unit,
    hidden: Boolean,
    totals: List<Pair<String, Long>>,
    icons: Map<String, String> = emptyMap(),
) {
    var showAll by remember { mutableStateOf(false) }
    Panel {
        Text("App time", style = MaterialTheme.typography.titleLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(showPartner, { onShowPartner(true) }, { Text(partnerName) })
            FilterChip(!showPartner, { onShowPartner(false) }, { Text(myName) })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("Today" to 1, "Week" to 7, "Month" to 30, "Year" to 365).forEach { (text, n) ->
                FilterChip(days == n, { onDays(n) }, { Text(text, maxLines = 1) })
            }
        }
        if (hidden) {
            Text("Hidden while your partner's sharing is off.")
        } else if (totals.isEmpty()) {
            Text("Nothing recorded yet.")
        } else {
            val colors = listOf(Color(0xFF5561C9), Color(0xFFD94F78), Color(0xFF1F9E8A),
                Color(0xFFD99A1E), Color(0xFF8E5BD0))
            val grey = Color(0xFFA89AA0)
            val all = totals.sumOf { it.second }.coerceAtLeast(1)
            val rest = totals.drop(5).sumOf { it.second }

            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Canvas(Modifier.size(190.dp).padding(14.dp)) {
                    var start = -90f
                    val slices = totals.take(5).map { it.second } + rest
                    slices.forEachIndexed { i, secs ->
                        val sweep = secs * 360f / all
                        drawArc(colors.getOrElse(i) { grey }, start, sweep, useCenter = false, style = Stroke(26.dp.toPx()))
                        start += sweep
                    }
                }
                Text(duration(all), fontWeight = FontWeight.Bold)
            }

            // every app is listed by name; the grey ones share the grey slice of the ring
            (if (showAll) totals else totals.take(6)).forEachIndexed { i, (app, secs) ->
                val color = colors.getOrElse(i) { grey }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        AppIcon(app, icons[app])
                        Text(app, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${duration(secs)} · ${secs * 100 / all}%")
                    }
                    Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceVariant)) {
                        Box(Modifier.fillMaxWidth(secs.toFloat() / all).fillMaxHeight().background(color))
                    }
                }
            }
            if (totals.size > 6) {
                TextButton(onClick = { showAll = !showAll }) {
                    Text(if (showAll) "Show less" else "Show all ${totals.size} apps")
                }
            }
        }
    }
}

@Composable
private fun AppIcon(app: String, encoded: String?) {
    val image = remember(encoded) {
        encoded?.let {
            val bytes = Base64.decode(it, Base64.NO_WRAP)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
        }
    }
    if (image != null) {
        Image(image, null, Modifier.size(32.dp))
    } else {
        Box(Modifier.size(32.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center) {
            Text(app.take(1).uppercase(), fontWeight = FontWeight.Bold)
        }
    }
}

private fun ago(seconds: Long) = if (seconds < 60) "just now" else "${duration(seconds)} ago"

fun duration(seconds: Long) = when {
    seconds < 60 -> "under 1 min"
    seconds < 3600 -> "${seconds / 60} min"
    else -> "${seconds / 3600} h ${seconds % 3600 / 60} min"
}
