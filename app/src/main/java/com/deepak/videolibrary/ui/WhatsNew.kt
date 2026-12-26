package com.deepak.videolibrary.ui

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * The "What's new" notes. [RELEASE] changes whenever the notes below change, so the pop-up shows once per set of notes
 * (not on every build), and can be opened again from Settings.
 */
internal object WhatsNew {
    const val RELEASE = "2026-12-26-smooth-playback"

    val notes: List<Pair<String, String>> = listOf(
        "Smooth playback that fits the device" to "With smooth playback (60) on, a film that is too much for this device at its full size goes to a lighter size by itself after some seconds, and the next film usually starts there, so it plays evenly from the start.",
        "Smooth playback is smoother" to "With smooth playback (60) on, older pictures no longer flash up between the new ones, and movement is more even.",
        "A lighter start on phones" to "On a phone, smooth playback (60) now starts at 900p, because larger sizes don't last there once the phone is warm. If you had picked a larger size on your phone, pick it again in Settings > Player.",
        "No test at the first start" to "SkyWing no longer asks for a test when you start it for the first time. The test is in Settings > Player now, as \"Check what this device can do\". It runs only when you tap it. A result from before this version no longer counts.",
        "HDR and Dolby Vision" to "HDR and Dolby Vision films play in regular mode. With smooth playback (60) on, the player says so when such a film starts.",
        "4K films play more evenly" to "A film that is larger than your screen and plays without smooth playback (60) plays more evenly on screens that can do 120 and also a slower rate such as 48, as some tablets can. On other screens it plays as before.",
        "Jumps with smooth playback" to "With smooth playback (60) on, a film goes on reliably after a jump.",
        "Every film at its own speed" to "Smooth playback takes each film at the speed it was made with. Films that already have 60 pictures a second play as they are.",
        "Downloads only over Wi-Fi" to "On the Downloads page you can now choose \"Download films only over Wi-Fi\". Then nothing is downloaded over mobile data or a phone's hotspot, and what waits goes on by itself when there is Wi-Fi. It is off until you switch it on, for each device by itself.",
        "Your folders on every device" to "Virtual and Custom folders you make on one device show on your others too, with the subfolders you renamed or took out and what you hid. The first time, the folders of your devices are put together, and folders with the same name become one. It needs SkyWing Server 0.10.",
        "The right picture at once" to "After a jump, and when Auto goes back to the full size, an MKV film goes on with the picture of that place at once.",
        "Subtitles when the connection breaks off" to "A video with a subtitle on plays on as far as it is loaded, and loads the rest when the connection is back.",
        "Downloads that don't wait for each other" to "Away from home, videos from SkyWing Server are downloaded even when others in the list wait for your drive. Those keep their place and come when the drive is there again.",
        "SkyWing follows your server" to "When SkyWing Server gets another address in your home, this device learns it by itself and doesn't have to be paired again. The server needs its address for outside your home for that.",
        "When the server restarts" to "A smaller copy waits for the server and then goes on by itself in its size, and Auto stays on. Retry asks the server again.",
        "Plays only at home" to "Away from home, the player says so at once when a video isn't on SkyWing Server and your drive can't be reached.",
        "Downloads you can count on" to "A download goes on where it stopped, and Cancel always counts. When downloads can't go on, for example because of a wrong password, each waiting file says why.",
        "WMV videos" to "WMV videos from the drive play to their end, and go on by themselves after a short drop of the connection.",
        "When a video is over" to "The player closes by itself and you are back in the library. When the list has another video, that one starts, as before.",
        "Stills that keep up" to "On a slow connection too, the small picture above the seek bar is the one for the place your finger is at now.",
        "Subtitles without the black box" to "Subtitles are white with a thin dark edge, and you see the film behind them. When captions are switched on in Android's settings, the look you set there stays.",
        "Auto follows your connection" to "Away from home, a video on Auto goes on in a smaller size when the connection gets slow, before it has to stop. When the connection is good again, it goes back up. Open Quality to see the size it has now. A size you pick yourself stays, and the full size stays while a subtitle you picked is on. A subtitle that a video turns on by itself is missing in the smaller size and comes back with the full one. It needs SkyWing Server 0.7.",
        "A tick for subtitles too" to "Audio and subtitles, in the player's menu, marks the subtitle that is on, or Off. WMV videos have the ticks as well.",
        "Every kind of HDR" to "With SkyWing Server 0.8, covers and the small pictures above the seek bar of HDR films have their real colours, and Dolby Vision films can play as a smaller copy too. More Dolby Vision films show their picture on a device without Dolby Vision.",
        "Choose the sound in a smaller copy" to "A smaller copy starts in English when the film has it. Audio and subtitles, in the player's menu, lists the film's other sounds: pick one, and the copy goes on from the same moment with it. The sound you hear stays when you change the quality. Subtitles still need Original. It needs SkyWing Server 0.8.",
        "English first" to "When a video has several languages, English stands at the top of the list and is the sound the video starts with. A tick shows the sound that is on. WMV videos do the same.",
        "When this device can't show a film" to "The player says so in plain words while the sound plays. If the server has a smaller copy that this device can show, that plays by itself.",
        "Smaller copies away from home" to "Away from home a video now plays in a size that suits your connection. SkyWing Server makes it while you watch. Quality, at the bottom right of the player, says what is picked: Auto, Original, 1080p or 720p. Open it to see the size Auto uses. At home Auto plays the full size. A smaller copy has no subtitles; for those, pick Original. It needs SkyWing Server 0.7.",
        "A tidier player" to "Lock, the queue and the menu are at the top. Smoothing, speed, zoom, rotate and Quality are at the bottom. The menu holds Audio and subtitles, Picture in picture and Reset zoom; the other choices moved to Settings > Player. A phone call pauses the video, and it stays paused until you press play.",
        "Set up SkyWing" to "A new device asks how to start. \"Use a SkyWing Server\" needs only a pairing code, no drive: pair at home, on the same Wi-Fi as the server. \"Use a drive (SMB)\" works as before.",
        "Deleted films leave Hidden items" to "On a library that uses SkyWing Server, a hidden film that was deleted from the drive no longer stays in Settings > Hidden items.",
        "Stop on one device, go on with the other" to "Stop on one device and go on at the same place on the other. It works while the library uses SkyWing Server; places kept while the server is away are sent later.",
        "One Continue watching" to "Continue watching is the same on all your devices. A film you remove from it on one device goes from the others too. The first time, the places already on this device are shared, once.",
        "Set up artwork, step by step" to "Four short steps on the SkyWing Server page: permission to look online, the two keys, which service comes first, and where pictures go.",
        "Fingerprint or PIN for admin steps" to "Type the server's admin password once and tick \"Use fingerprint or PIN next time\". After that the phone asks for your fingerprint or PIN instead. It is off until you tick it, and you can forget the saved password at any time.",
        "Covers from SkyWing Server" to "While this library uses SkyWing Server, thumbnails, covers, posters and portraits come from the server, so every device shows the same ones. They are kept on this device, so they show when the server is away too.",
        "Your choices go everywhere" to "A cover, a moving cover or a frame you choose is sent to the server, and your other devices show it after their next sync. Choices made while the server is away are sent later.",
        "Your old covers come along" to "The first time, the covers and matches you chose on this device are copied to the server, once. A note tells you when it is done.",
        "One review list" to "Scene matches, portraits and movie posters that need you are the same on every device. Change cover searches through the server, with its keys.",
        "Stills while you drag" to "On films the server has stills for, a small picture shows above the seek bar while you drag it.",
        "Artwork on the admin page" to "The server's artwork settings, provider keys, jobs and \"Use this device's artwork settings\" are on the SkyWing Server page. Folders can be marked as organized, so their covers stay as they are.",
        "SkyWing Server" to "Attach this library to your SkyWing Server in Settings > SkyWing Server. The server scans the drive, and this device fills its library from the server.",
        "Play from the server, at home and away" to "Videos play from the server, also away from home. If the server goes away during a film, a library with a drive carries on over the drive from the same moment; a device set up with the server only stops, and Retry tries again. A note tells you once when a large video plays at full size away from home and may pause.",
        "Hides follow you" to "Hiding and unhiding are sent to the server, so your other devices see them too. Taps made while the server is away are sent later.",
        "Downloads from the server" to "Downloads come from the server when it is there, and carry on where they stopped.",
        "Moving and deleting files" to "Move, copy, rename and delete work on the drive at home, or away with Remote access on. The server then rescans those places. A device set up with the server only has no drive, so it has no file actions.",
        "Server settings" to "Scan now, paired devices, a pairing code and the admin password are on the SkyWing Server page. Stop using SkyWing Server keeps your library when it has a drive. With the server only, it clears the library and Videos shows \"Set up SkyWing\" again.",
        "Not attached? Nothing changes" to "A library that is not attached works exactly as before.",
    )

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("whats_new", Context.MODE_PRIVATE)

    fun seen(context: Context): Boolean = prefs(context).getString("seen", null) == RELEASE

    fun markSeen(context: Context) {
        prefs(context).edit().putString("seen", RELEASE).apply()
    }
}

@Composable
internal fun WhatsNewDialog(onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { SettingsDialogTitle("What's new") },
        text = {
            Column(
                Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                WhatsNew.notes.forEach { (title, body) ->
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(title, style = MaterialTheme.typography.titleSmall)
                        Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = settingsClick(onClose)) { Text("Got it") } },
    )
}
