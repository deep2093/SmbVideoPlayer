package com.skywing.desktop.network

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.TooltipArea
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.skywing.desktop.EnterAction
import com.skywing.desktop.KeyboardDialogWindow
import androidx.compose.ui.window.rememberDialogState
import com.skywing.desktop.ColumnScrollbar
import com.skywing.desktop.LocalSkyTheme
import com.skywing.desktop.SignInKind
import com.skywing.desktop.SkyButton
import com.skywing.desktop.SkyChipBar
import com.skywing.desktop.SkyField
import com.skywing.desktop.SkyIcon
import com.skywing.desktop.SkyIconView
import com.skywing.desktop.SkyTooltip
import com.skywing.desktop.WindowChrome
import com.skywing.desktop.accessibleDescription
import com.skywing.desktop.accessibleName
import com.skywing.desktop.fingerScroll
import com.skywing.desktop.focusRing
import com.skywing.desktop.skyClickable
import com.skywing.desktop.ui.adaptive.LocalAdaptive
import com.skywing.desktop.ui.theme.LineShape
import com.skywing.desktop.ui.theme.SkyRadius
import java.awt.Dimension
import java.awt.GraphicsEnvironment
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection

/**
 * The Add network drive dialog (design 5.2, board AddDrive.png): Where, Sign in, Choose share and, when SkyWing already
 * has a drive, New or replace. A separate window like `PlaybackProblemDialog`, so it shows above the video. [state]
 * decides everything and does the network work off the screen thread; this only draws it. Esc and the window's ✕
 * close it ([onClose]); with a Replace choice, Add drive first asks in [DriveConfirmDialog]. The state's work starts
 * when the dialog shows and stops when it goes, whatever scope the state was given.
 */
@Composable
internal fun AddNetworkDriveDialog(state: AddDriveDialogState, onClose: () -> Unit) {
    val theme = LocalSkyTheme.current
    val size = remember { fitted(DpSize(600.dp, 680.dp)) }
    LaunchedEffect(state) { state.start() }
    DisposableEffect(state) { onDispose { state.close() } }
    KeyboardDialogWindow(
        onCloseRequest = onClose,
        title = state.title,
        state = rememberDialogState(size = size),
        onKeyEvent = { escapeDoes(it, onClose) },
    ) {
        LaunchedEffect(theme) { WindowChrome.apply(window, theme) }
        // Never a minimum bigger than the screen (a small screen at 200 %).
        LaunchedEffect(Unit) { window.minimumSize = Dimension(minOf(MIN_WIDTH, size.width.value.toInt()), minOf(MIN_HEIGHT, size.height.value.toInt())) }
        AddDriveContent(state, onClose)
        state.confirming?.let { choice ->
            val (title, text) = replaceConfirm(choice)
            DriveConfirmDialog(title, text, "Replace", state::confirmReplace, state::cancelReplace)
        }
    }
}

/** The dialog's size, made smaller to fit the screen's work area (at 200 % a 1080p screen is 540 dp high). */
private fun fitted(size: DpSize): DpSize {
    val area = runCatching { GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds }.getOrNull() ?: return size
    return DpSize(minOf(size.width, (area.width - 32).dp), minOf(size.height, (area.height - 32).dp))
}

/** What [AddNetworkDriveDialog] shows: the title and step bar, the step (it scrolls), and the buttons, always in view. */
@Composable
internal fun AddDriveContent(state: AddDriveDialogState, onClose: () -> Unit) {
    val c = LocalSkyTheme.current.colors
    val first = remember { FocusRequester() }
    Column(Modifier.fillMaxSize().background(c.layer3)) {
        Column(Modifier.padding(start = 28.dp, end = 28.dp, top = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(state.title, color = c.text, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            StepBar(state.flow.steps, state.step)
        }
        val scroll = rememberScrollState()
        Box(Modifier.weight(1f).fillMaxWidth()) {
            Column(
                Modifier.fillMaxSize().fingerScroll(scroll).verticalScroll(scroll).padding(horizontal = 28.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                when (state.step) {
                    AddStep.WHERE -> WhereStep(state, first)
                    AddStep.SIGN_IN -> SignInStep(state, first)
                    AddStep.CHOOSE_SHARE -> ShareStep(state, first)
                    AddStep.NEW_OR_REPLACE -> ReplaceStep(state, first)
                }
                state.message?.let { Said(it, c.danger) }
                state.progress?.let { Said(it, c.textSecondary) }
            }
            ColumnScrollbar(scroll, Modifier.align(Alignment.CenterEnd).padding(end = 4.dp))
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (state.canGoBack) SkyButton(BACK, state::back, primary = false) else SkyButton(CANCEL, onClose, primary = false)
            if (state.step == AddStep.SIGN_IN) SkyButton(CHECK, state::check, enabled = state.canCheck, subtle = true)
            Spacer(Modifier.weight(1f))
            SkyButton(state.primaryLabel, state::primary, enabled = state.canGoOn)
        }
    }
    // Each step starts on its first field or choice, so the keyboard can go straight on.
    LaunchedEffect(state.step) {
        withFrameNanos {}
        runCatching { first.requestFocus() }
    }
}

/** The steps with a line over each; the done and current ones in the accent. A screen reader hears each step's name. */
@Composable
private fun StepBar(steps: List<AddStep>, current: AddStep) {
    val c = LocalSkyTheme.current.colors
    val at = steps.indexOf(current)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        steps.forEachIndexed { index, step ->
            val here = index == at
            Column(
                Modifier.weight(1f).clearAndSetSemantics {
                    text = AnnotatedString(step.title)
                    stateDescription = "Step ${index + 1} of ${steps.size}" + if (here) ", current" else ""
                },
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(Modifier.fillMaxWidth().height(3.dp).clip(LineShape).background(if (index <= at) c.accent else c.control))
                Text(
                    "${index + 1} · ${step.title}",
                    color = if (here) c.text else c.textSecondary,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = if (here) FontWeight.SemiBold else null,
                    maxLines = 2,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WhereStep(state: AddDriveDialogState, first: FocusRequester) {
    val c = LocalSkyTheme.current.colors
    val editing = state.editing
    val others = remember { FocusRequester() }
    // Enter goes on as the main button does (M5 spec 6.4); with the other addresses open, it moves to them first.
    val goOn = EnterAction.Done(state.canGoOn, state::primary)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Label(ADDRESS)
        if (editing != null) {
            Text(editing.primaryAddress, color = c.text, style = MaterialTheme.typography.bodyLarge)
            Hint(MAIN_ADDRESS_FIXED)
        } else {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SkyField(
                    state.address, { state.address = it }, ADDRESS, Modifier.weight(1f).focusRequester(first),
                    enter = if (state.othersOpen) EnterAction.Next(others) else goOn,
                )
                SkyButton(FIND, state::findDrives, enabled = !state.busy, primary = false)
            }
            Hint(state.addressProblem ?: ADDRESS_HELP, if (state.addressProblem != null) c.danger else c.textSecondary)
        }
    }
    if (editing == null) {
        if (state.found.isNotEmpty()) {
            Hint(FOUND)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                state.found.forEach { found -> SkyButton(found, { state.pickFound(found) }, primary = false) }
            }
        }
        state.foundNote?.let { Said(it, c.textSecondary) }
    }
    Expander(ADVANCED_OTHERS, state.othersOpen) { state.othersOpen = it }
    if (state.othersOpen) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Label(OTHERS)
            val field = if (editing != null) Modifier.fillMaxWidth().focusRequester(first) else Modifier.fillMaxWidth()
            SkyField(state.others, { state.others = it }, OTHERS, field.focusRequester(others), enter = goOn)
            Hint(OTHERS_HELP)
        }
    }
}

@Composable
private fun SignInStep(state: AddDriveDialogState, first: FocusRequester) {
    state.target?.let { AddressCard(it.root ?: it.host, state.alsoTries, onChange = if (state.editing == null) state::back else null) }
    // A drive on a server SkyWing already signs in to says so in its note instead.
    if (state.kind == SignInKind.WINDOWS && state.signInNote == null) Hint(WINDOWS_SIGN_IN)
    SkyChipBar(
        listOf(GUEST, PASSWORD_KIND),
        selected = when (state.kind) {
            SignInKind.GUEST -> 0
            SignInKind.PASSWORD -> 1
            SignInKind.WINDOWS -> -1
        },
        onSelect = { state.chooseKind(if (it == 0) SignInKind.GUEST else SignInKind.PASSWORD) },
    )
    state.signInNote?.let { Hint(it) }
    val password = remember { FocusRequester() }
    val domain = remember { FocusRequester() }
    // Enter: username → password → domain (when Advanced is open), and the last one signs in (M5 spec 6.4).
    val signIn = EnterAction.Done(state.canGoOn, state::primary)
    if (state.kind == SignInKind.PASSWORD) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Label(USERNAME)
                SkyField(
                    state.user, { state.user = it }, USERNAME, Modifier.fillMaxWidth().focusRequester(first),
                    enter = EnterAction.Next(password),
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Label(PASSWORD)
                SkyField(
                    state.password, { state.password = it }, PASSWORD, Modifier.fillMaxWidth().focusRequester(password),
                    secret = !state.showPassword,
                    // The cursor goes back to the box, so typing (and the touch keyboard) carry on (M5 spec 6.5).
                    trailing = {
                        ShowPassword(state.showPassword) {
                            state.showPassword = it
                            runCatching { password.requestFocus() }
                        }
                    },
                    enter = if (state.domainOpen) EnterAction.Next(domain) else signIn,
                )
            }
        }
        Remember(state.remember) { state.remember = it }
    }
    GuestNote()
    if (state.kind == SignInKind.PASSWORD) {
        Expander(ADVANCED_DOMAIN, state.domainOpen) { state.domainOpen = it }
        if (state.domainOpen) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Label(DOMAIN)
                SkyField(state.domain, { state.domain = it }, DOMAIN, Modifier.fillMaxWidth().focusRequester(domain), enter = signIn)
            }
        }
    }
    state.report?.let { Report(it) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ShareStep(state: AddDriveDialogState, first: FocusRequester) {
    val c = LocalSkyTheme.current.colors
    Hint(if (state.editing == null) PICK_SHARE else SHARE_FIXED)
    FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        state.shares.forEach { name -> ShareCard(name, name == state.share, enabled = state.editing == null) { state.pickShare(name) } }
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Label(DRIVE_NAME)
        SkyField(
            state.name, state::editName, DRIVE_NAME, Modifier.fillMaxWidth().focusRequester(first),
            enter = EnterAction.Done(state.canGoOn, state::primary),
        )
    }
    when (val problem = state.problem) {
        null -> Unit
        is ShareProblem.AlreadyADrive -> {
            Said(problem.text, c.danger)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SkyButton(OPEN, state::openDrive, primary = false)
                SkyButton(EDIT, state::editDrive, primary = false)
            }
        }
        is ShareProblem.NameTaken -> Said(problem.text, c.danger)
    }
}

@Composable
private fun ReplaceStep(state: AddDriveDialogState, first: FocusRequester) {
    val c = LocalSkyTheme.current.colors
    Text(NEW_DRIVE, color = c.text, style = MaterialTheme.typography.titleMedium)
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Choice(ADD_AS_ANOTHER, null, state.flow.replacing == null, Modifier.focusRequester(first)) { state.choose(null) }
        state.flow.choices.forEach { choice ->
            Choice(replaceLabel(choice), choiceDetail(choice), state.flow.replacing == choice) { state.choose(choice) }
        }
    }
    // A taken name is asked about here, where Replace of that drive may keep it; Back changes the name.
    (state.problem as? ShareProblem.NameTaken)?.let { Said(it.text, c.danger) }
}

/** The drive being added, as the board's card: its address, the other addresses it also tries, and Change. */
@Composable
private fun AddressCard(address: String, alsoTries: List<String>, onChange: (() -> Unit)?) {
    val c = LocalSkyTheme.current.colors
    val shape = RoundedCornerShape(SkyRadius.control)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(c.layer2).border(1.dp, c.stroke, shape).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SkyIconView(SkyIcon.Cloud, c.accent, size = 20.dp)
        Column(Modifier.weight(1f)) {
            Text(address, color = c.text, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (alsoTries.isNotEmpty()) Text("Also tries " + alsoTries.joinToString(", "), color = c.textSecondary, style = MaterialTheme.typography.bodySmall)
        }
        if (onChange != null) SkyButton(CHANGE, onChange, subtle = true)
    }
}

/** The eye in the Password field: a check box for screen readers, on while the password shows. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ShowPassword(shown: Boolean, onChange: (Boolean) -> Unit) {
    val c = LocalSkyTheme.current.colors
    val shape = RoundedCornerShape(SkyRadius.control)
    TooltipArea(tooltip = { SkyTooltip(SHOW_PASSWORD) }, delayMillis = 600) {
        Box(
            Modifier.size(40.dp).clip(shape).pointerHoverIcon(PointerIcon.Hand).focusRing(shape)
                .toggleable(shown, role = Role.Checkbox, onValueChange = onChange).accessibleDescription(SHOW_PASSWORD),
            contentAlignment = Alignment.Center,
        ) {
            SkyIconView(if (shown) SkyIcon.VisibilityOff else SkyIcon.Visibility, c.textSecondary, size = 20.dp)
        }
    }
}

/** Remember password, on by default, and where the password is kept. Clicking the words ticks the box too. */
@Composable
private fun Remember(checked: Boolean, onChange: (Boolean) -> Unit) {
    val c = LocalSkyTheme.current.colors
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(
            checked = checked,
            onCheckedChange = onChange,
            modifier = Modifier.accessibleDescription(REMEMBER),
            colors = CheckboxDefaults.colors(checkedColor = c.accent, checkmarkColor = c.onAccent, uncheckedColor = c.textSecondary),
        )
        Text(
            buildAnnotatedString {
                withStyle(SpanStyle(color = c.text)) { append(REMEMBER) }
                withStyle(SpanStyle(color = c.textSecondary)) { append(" · $REMEMBER_WHERE") }
            },
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.pointerInput(checked) { detectTapGestures { onChange(!checked) } },
        )
    }
}

/** The Windows 11 guest note (board). */
@Composable
private fun GuestNote() {
    val c = LocalSkyTheme.current.colors
    val shape = RoundedCornerShape(SkyRadius.control)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(c.warning.copy(alpha = 0.10f)).border(1.dp, c.warning.copy(alpha = 0.45f), shape)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        SkyIconView(SkyIcon.Info, c.warning, size = 18.dp)
        Text(GUEST_NOTE, color = c.text, style = MaterialTheme.typography.bodyMedium)
    }
}

/** Check connection's report, as it will be copied, with Copy report (here and on a saved drive's row). */
@Composable
internal fun Report(report: CheckReport) {
    val c = LocalSkyTheme.current.colors
    val shape = RoundedCornerShape(SkyRadius.control)
    val text = report.text()
    Column(
        Modifier.fillMaxWidth().clip(shape).background(c.layer2).border(1.dp, c.stroke, shape).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text, color = c.text, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
        SkyButton(COPY_REPORT, { runCatching { Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null) } }, primary = false)
    }
}

/** One share as a card to pick (a radio button for screen readers, named by the share). */
@Composable
private fun ShareCard(name: String, selected: Boolean, enabled: Boolean, onSelect: () -> Unit) {
    val c = LocalSkyTheme.current.colors
    val shape = RoundedCornerShape(SkyRadius.control)
    Row(
        Modifier.widthIn(min = 160.dp, max = 260.dp).heightIn(min = LocalAdaptive.current.minTarget).clip(shape)
            .background(if (selected) c.accentSubtle else c.layer2).border(1.dp, if (selected) c.accent else c.stroke, shape)
            .pointerHoverIcon(PointerIcon.Hand).focusRing(shape)
            .selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = onSelect)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        SkyIconView(SkyIcon.Folder, if (selected) c.accent else c.textSecondary, size = 20.dp)
        Text(name, color = c.text, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * One New or replace choice: a round mark, its name, and the line under it (spec sketch). A screen reader hears the
 * name alone ("Replace USB", design 5.2) and the line as its description.
 */
@Composable
private fun Choice(title: String, detail: String?, selected: Boolean, modifier: Modifier = Modifier, onSelect: () -> Unit) {
    val c = LocalSkyTheme.current.colors
    val shape = RoundedCornerShape(SkyRadius.control)
    Row(
        modifier.fillMaxWidth().clip(shape).background(if (selected) c.accentSubtle else c.layer2)
            .border(1.dp, if (selected) c.accent else c.stroke, shape)
            .pointerHoverIcon(PointerIcon.Hand).focusRing(shape)
            .selectable(selected, role = Role.RadioButton, onClick = onSelect)
            .accessibleName(title)
            .then(if (detail != null) Modifier.accessibleDescription(detail) else Modifier)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(18.dp).border(2.dp, if (selected) c.accent else c.textSecondary, CircleShape), contentAlignment = Alignment.Center) {
            if (selected) Box(Modifier.size(8.dp).clip(CircleShape).background(c.accent))
        }
        // The texts are drawn only: the row's own name and description above are what is read.
        Column(Modifier.weight(1f).clearAndSetSemantics {}, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = c.text, style = MaterialTheme.typography.bodyMedium)
            if (detail != null) Text(detail, color = c.textSecondary, style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** "▸ Advanced: …": opens and closes what is under it. */
@Composable
private fun Expander(label: String, open: Boolean, onToggle: (Boolean) -> Unit) {
    val c = LocalSkyTheme.current.colors
    Row(
        Modifier.heightIn(min = LocalAdaptive.current.minTarget - 8.dp).clip(RoundedCornerShape(SkyRadius.control))
            .skyClickable({ onToggle(!open) }, role = Role.Button).semantics { stateDescription = if (open) "expanded" else "collapsed" }
            .padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        SkyIconView(if (open) SkyIcon.ExpandMore else SkyIcon.ChevronRight, c.textSecondary, size = 18.dp)
        Text(label, color = c.textSecondary, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun Label(text: String) {
    Text(text, color = LocalSkyTheme.current.colors.text, style = MaterialTheme.typography.labelLarge)
}

@Composable
private fun Hint(text: String, color: androidx.compose.ui.graphics.Color = LocalSkyTheme.current.colors.textSecondary) {
    Text(text, color = color, style = MaterialTheme.typography.bodySmall)
}

/** A line a screen reader reads out when it appears or changes (a problem, what is running). */
@Composable
private fun Said(text: String, color: androidx.compose.ui.graphics.Color) {
    Text(text, color = color, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
}

private const val MIN_WIDTH = 520
private const val MIN_HEIGHT = 420
private const val BACK = "Back"
private const val CANCEL = "Cancel"
private const val CHECK = "Check connection"
private const val COPY_REPORT = "Copy report"
private const val ADDRESS = "Drive address"
private const val FIND = "Find drives"
private const val FOUND = "Drives that answered:"
private const val MAIN_ADDRESS_FIXED = "The main address can't be changed: a drive at a new address is added as another drive."
private const val ADVANCED_OTHERS = "Advanced: other addresses"
private const val OTHERS = "Other addresses"
private const val OTHERS_HELP = "If your router sometimes gives the drive a different address"
private const val CHANGE = "Change"
private const val GUEST = "Guest (no password)"
private const val PASSWORD_KIND = "Username and password"
private const val USERNAME = "Username"
private const val PASSWORD = "Password"
private const val SHOW_PASSWORD = "Show password"
private const val REMEMBER = "Remember password"
private const val REMEMBER_WHERE = "saved in Windows Credential Manager, not in SkyWing"
private const val GUEST_NOTE =
    "Windows 11 blocks guest access to many router drives. If Guest doesn't work, use the account you set up for USB sharing on the router."
private const val ADVANCED_DOMAIN = "Advanced: domain or workgroup"
private const val DOMAIN = "Domain or workgroup"
private const val PICK_SHARE = "Pick the share to add. SkyWing adds the whole share."
private const val SHARE_FIXED = "A drive keeps its share; its name can change."
private const val DRIVE_NAME = "Drive name"
private const val OPEN = "Open"
private const val EDIT = "Edit"
private const val NEW_DRIVE = "Is this a new drive?"
