package com.skywing.desktop.network

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.skywing.desktop.LocalSkyTheme
import com.skywing.desktop.ShareHosts
import com.skywing.desktop.SignInKind
import com.skywing.desktop.SkyButton
import com.skywing.desktop.SkyIcon
import com.skywing.desktop.SkyIconView
import com.skywing.desktop.WindowsShareProfile
import com.skywing.desktop.skyPanel
import com.skywing.desktop.ui.theme.SkyRadius
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * What a saved drive's row says after Check connection (or a reconnect): its dot, its line, and the check's report.
 * [needsSignIn]: the check's sign-in was wrong or missing ([Reconnect.asksToSignIn]), so the page also opens the dialog
 * at Sign in for the drive, as Open does.
 */
internal data class DriveStatus(val connected: Boolean, val text: String, val report: CheckReport? = null, val needsSignIn: Boolean = false)

/** "Connected via 192.0.2.249 · Wi-Fi": the kind only when it is Wi-Fi or Ethernet. */
internal fun connectedVia(address: String, kind: String): String =
    "Connected via $address" + if (kind == "Wi-Fi" || kind == "Ethernet") " · $kind" else ""

/** A Found on this PC row's name, as screen readers hear it: "Y: on \\server\share". */
internal fun foundName(letter: Char, share: String): String = "$letter: on $share"

/**
 * Check connection on a saved drive's row (design 5.6): the network, port 445 on every address, the sign-in the drive
 * uses (guest, or what Windows holds for it) and the share list. Blocks on the network, so it runs on the IO threads;
 * leaving the page stops it before its next call to Windows. A wrong or missing sign-in also sets
 * [DriveStatus.needsSignIn] (design 5.3).
 */
internal suspend fun checkDrive(
    drive: WindowsShareProfile,
    connector: SmbConnector,
    othersOf: (String) -> List<String> = ShareHosts::othersOf,
    network: (String?) -> NetworkInfo = ::currentNetwork,
    port: (String) -> Long? = ::probeSmbPort,
): DriveStatus? = withContext(Dispatchers.IO) {
    val target = DriveAddresses.parse(drive.primaryAddress) ?: return@withContext null
    val addresses = (listOf(target.host) + ShareHosts.parse(drive.alternateAddress) + othersOf(target.host)).distinctBy { it.lowercase() }
    var kind = ""
    var answered: String? = null
    var signedIn: Connected? = null
    val report = ConnectionCheck(
        network = { network(target.host).also { kind = it.kind } },
        port = { at ->
            ensureActive()
            port(at)
        },
        signIn = { at ->
            ensureActive()
            answered = at
            val result = if (drive.signIn == SignInKind.GUEST) connector.connect(at, target.share, "guest", CharArray(0))
            else connector.connect(at, target.share, null, null)
            result.also { signedIn = it }
        },
        shares = { at ->
            ensureActive()
            connector.listShares(at)
        },
    ).run(addresses)
    // The last step is the one that failed, unless all passed (an address that didn't answer isn't a failure on its own).
    val ok = report.steps.lastOrNull()?.ok == true
    DriveStatus(ok, if (ok) connectedVia(answered ?: target.host, kind) else NOT_CONNECTED, report, needsSignIn = Reconnect.asksToSignIn(signedIn))
}

/**
 * One saved drive (design 5.1): its name, address and status, the Windows sign-in note, and Open, Edit, Check
 * connection and Remove. The buttons move under the name when the window is narrow. A failed check shows its report.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SavedDriveRow(
    drive: WindowsShareProfile,
    status: DriveStatus?,
    checking: Boolean,
    enabled: Boolean,
    onOpen: () -> Unit,
    onEdit: () -> Unit,
    onCheck: () -> Unit,
    onRemove: () -> Unit,
) {
    val theme = LocalSkyTheme.current
    Column(
        Modifier.fillMaxWidth().skyPanel(RoundedCornerShape(SkyRadius.panel)).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                Modifier.widthIn(min = 220.dp).weight(1f).align(Alignment.CenterVertically),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SkyIconView(SkyIcon.Cloud, theme.accent)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(drive.name, color = theme.ink, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(drive.primaryAddress, color = theme.muted, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (drive.signIn == SignInKind.WINDOWS) Text(WINDOWS_SIGN_IN, color = theme.muted, style = MaterialTheme.typography.bodySmall)
                    when {
                        checking -> Said(CHECKING_DRIVE, null)
                        status != null -> Said(status.text, status.connected)
                    }
                }
            }
            val center = Modifier.align(Alignment.CenterVertically)
            SkyButton(OPEN, onOpen, center, enabled = enabled, primary = false)
            SkyButton(EDIT, onEdit, center, enabled = enabled, primary = false)
            SkyButton(CHECK, onCheck, center, enabled = enabled && !checking, primary = false)
            SkyButton(REMOVE, onRemove, center, enabled = enabled, primary = false)
        }
        status?.report?.takeIf { !status.connected }?.let { Report(it) }
    }
}

/** A drive letter Windows maps that isn't a saved drive yet: "Y: on \\server\share" and Add Y:. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FoundDriveRow(letter: Char, share: String, enabled: Boolean, onAdd: () -> Unit) {
    val theme = LocalSkyTheme.current
    FlowRow(
        Modifier.fillMaxWidth().skyPanel(RoundedCornerShape(SkyRadius.panel)).padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            Modifier.widthIn(min = 220.dp).weight(1f).align(Alignment.CenterVertically),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SkyIconView(SkyIcon.Cloud, theme.muted)
            Text(foundName(letter, share), color = theme.ink, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        SkyButton("Add $letter:", onAdd, Modifier.align(Alignment.CenterVertically), enabled = enabled, primary = false, icon = SkyIcon.Add)
    }
}

/** The status line: a dot (green when connected, red when not, none while checking) and words a screen reader reads out. */
@Composable
private fun Said(text: String, connected: Boolean?) {
    val c = LocalSkyTheme.current.colors
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (connected != null) Box(Modifier.size(8.dp).clip(CircleShape).background(if (connected) c.success else c.danger))
        Text(
            text, color = c.textSecondary, style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
}

private const val OPEN = "Open"
private const val EDIT = "Edit"
private const val CHECK = "Check connection"
private const val REMOVE = "Remove"
/** A saved drive's line when Check connection or the reconnect at start didn't connect it. */
internal const val NOT_CONNECTED = "Not connected"
private const val CHECKING_DRIVE = "Checking the connection…"
