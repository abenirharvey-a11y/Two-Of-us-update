package com.twoofus.app

import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.tooling.preview.Preview

// Sample data only. Nothing here reads the phone or talks to Firebase.

private fun person(name: String, sharing: Boolean, app: String): Map<String, Any> {
    val now = System.currentTimeMillis()
    return if (!sharing) mapOf("name" to name, "sharing" to false)
    else mapOf("name" to name, "sharing" to true, "app" to app, "since" to now - 12 * 60_000,
        "updated" to now, "battery" to 64L, "lat" to 1.3521, "lng" to 103.8198)
}

private val sampleTotals = listOf("YouTube" to 4200L, "WhatsApp" to 2700L, "Chrome" to 1500L,
    "Instagram" to 1200L, "Spotify" to 900L, "Maps" to 300L, "Camera" to 120L)

@Composable
private fun Demo(start: String, partnerSharing: Boolean = true) {
    var screen by remember { mutableStateOf(start) }
    var name by remember { mutableStateOf("Alex") }
    var sharing by remember { mutableStateOf(true) }
    var theirs by remember { mutableStateOf(partnerSharing) }
    var showPartner by remember { mutableStateOf(true) }
    var days by remember { mutableIntStateOf(1) }

    AppFrame {
        ProfileView(name, onSave = { name = it }, onPhoto = {})
        when (screen) {
            "pairing" -> PairingView(onCreate = { screen = "waiting" }, onConnect = { screen = "home" })
            "waiting" -> {
                WaitingView("DEMO2345", onCancel = { screen = "pairing" })
                OutlinedButton(onClick = { screen = "home" }) { Text("Demo: partner joins") }
            }
            else -> {
                val mine = person(name, sharing, "Chrome")
                val partner = person("Sam", theirs, "YouTube")
                SharingRow(sharing) { sharing = it }
                OutlinedButton(onClick = { theirs = !theirs }) { Text("Demo: toggle partner's sharing") }
                AlertButtons(sharing) {}
                PersonCard(mine, "You")
                PersonCard(partner, "Your partner")
                Locations(listOf(mine, partner))
                PlacesView(listOf("Home", "Work"), sharing, onSave = {}, onRemove = {})
                val base = if (showPartner) sampleTotals else sampleTotals.reversed()
                AppTimeView("Sam", name, showPartner, { showPartner = it }, days, { days = it },
                    hidden = showPartner && !theirs,
                    totals = base.map { it.first to it.second * days }.sortedByDescending { it.second })
                TextButton(onClick = { screen = "pairing" }) { Text("Unpair") }
            }
        }
    }
}

@Preview(name = "1 Full flow", showBackground = true, heightDp = 800)
@Composable
private fun FlowPreview() = Demo("pairing")

@Preview(name = "2 Paired", showBackground = true, heightDp = 1300)
@Composable
private fun PairedPreview() = Demo("home")

@Preview(name = "3 Partner not sharing", showBackground = true, heightDp = 1000)
@Composable
private fun PausedPreview() = Demo("home", partnerSharing = false)
