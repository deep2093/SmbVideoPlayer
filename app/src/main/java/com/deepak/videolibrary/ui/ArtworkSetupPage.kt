package com.deepak.videolibrary.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.deepak.videolibrary.ServiceLocator
import com.deepak.videolibrary.metadata.SceneMetadataSettings
import com.deepak.videolibrary.server.AdminUnlockFlow
import com.deepak.videolibrary.server.NEEDS_SERVER
import com.deepak.videolibrary.server.ServerSetup
import com.deepak.videolibrary.server.SettingsWrite
import com.deepak.videolibrary.server.SetupActions
import com.deepak.videolibrary.server.SetupChoices
import com.deepak.videolibrary.server.SetupStep
import com.deepak.videolibrary.server.adminProblem
import com.deepak.videolibrary.server.back
import com.deepak.videolibrary.server.keyStatusText
import com.deepak.videolibrary.server.leaveNeedsConfirm
import com.deepak.videolibrary.server.next
import com.deepak.videolibrary.server.setupStepLine
import com.deepak.videolibrary.server.wantsUnlock
import com.skywing.api.KeyTestResult
import com.skywing.client.connect.ApiResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.lang.ref.WeakReference

/*
 * Settings → SkyWing Server → Set up artwork (Build 2, design 5.3; the owner's idea, 2026-12-14): the four things the
 * server needs to find pictures, one at a time: permission, keys, which service first, where the pictures go.
 */

/** Set by a page that asks before it is left ([ask] gets what leaving does); every way out of a page goes by [leave]. */
internal class LeaveGuard {
    var ask: ((go: () -> Unit) -> Unit)? = null

    fun leave(go: () -> Unit) {
        val asking = ask
        if (asking == null) go() else asking(go)
    }
}

/**
 * The setup under way. It lives with the app session ([UiSession]), not in the page: turning the screen builds the page
 * again, and another tab takes it away. Never holds a key.
 */
internal class ArtworkSetupState {
    var step by mutableStateOf(SetupStep.PERMISSION)

    /** The choices it started from; null until the server's settings are read. */
    var start by mutableStateOf<SetupChoices?>(null)
    var choices by mutableStateOf<SetupChoices?>(null)

    /** Left or finished: opened again, it starts over. */
    var over = false
    private var server: WeakReference<Any>? = null

    /** The page opens for [server]: it goes on where it was, unless it was over or belongs to another server. */
    fun open(server: Any): ArtworkSetupState {
        if (over || this.server?.get() !== server) {
            step = SetupStep.PERMISSION
            start = null
            choices = null
            over = false
        }
        this.server = WeakReference(server)
        return this
    }
}

/** The page in Settings: over this library's server, or the way to one. */
@Composable
internal fun ArtworkSetupSettings(state: ArtworkSetupState, guard: LeaveGuard, onLeave: () -> Unit) {
    val context = LocalContext.current
    val services = remember(context) { ServiceLocator.get(context) }
    val server = remember(services) { services.server }
    val attached = remember(services) { services.attachedSettings }
    if (server == null || attached == null) {
        SettingsGroup {
            RowState("Not connected", detail = "Pair with your SkyWing Server first.")
            RowGo("SkyWing Server", onClick = onLeave)
        }
        return
    }
    val setup = remember(state, server) { state.open(server) }
    ArtworkSetupPage(remember(server) { ServerSetup(server, attached) }, unlock = { say -> rememberAdminUnlock(server, say) }, setup, guard, onLeave)
}

/** The services a key can be saved for: the server's id and the name. */
private val KEY_SERVICES = listOf("stashdb" to "StashDB", "tpdb" to "ThePornDB")

/** What works now, when it is not one service's key. */
private const val THE_STEP = "step"

/**
 * The setup's four steps. [unlock] makes the admin unlock, with where its messages go. Each write asks for the unlock
 * when it has run out, once; nothing of steps 3 and 4 is sent before "Save and finish".
 */
@Composable
internal fun ArtworkSetupPage(
    actions: SetupActions,
    unlock: @Composable (say: (String) -> Unit) -> AdminUnlockFlow,
    state: ArtworkSetupState,
    guard: LeaveGuard,
    onLeave: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var step by state::step
    var start by state::start
    var choices by state::choices
    var noAnswer by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    var message by remember { mutableStateOf<String?>(null) }
    // What works now: a service's id, or THE_STEP.
    var working by remember { mutableStateOf<String?>(null) }
    var savedKeys by remember { mutableStateOf(emptySet<String>()) }
    val typedKeys = remember { mutableStateMapOf<String, String>() }
    val keyTests = remember { mutableStateMapOf<String, ApiResult<KeyTestResult>>() }
    var leaving by remember { mutableStateOf<(() -> Unit)?>(null) }
    val flow = unlock { message = it }

    LaunchedEffect(attempt) {
        if (choices == null) {
            noAnswer = false
            val now = try {
                actions.start()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            start = now
            choices = now
            noAnswer = now == null
        }
        savedKeys = KEY_SERVICES.map { it.first }.filter(actions::keySaved).toSet()
    }

    /** One job at a time. [action] is false when the server wants the unlock again; [onLocked] then says what next. */
    fun work(at: String, onLocked: () -> Unit = {}, action: suspend () -> Boolean) {
        if (working != null) return
        working = at
        scope.launch {
            var open = true
            try {
                open = action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = "Something went wrong. Try again."
            } finally {
                working = null
            }
            if (!open) onLocked()
        }
    }

    /** [work] with the admin unlock, which is asked for once more when it ran out meanwhile. */
    fun unlocked(at: String, again: Boolean = true, action: suspend () -> Boolean) {
        flow.ask(then = {
            work(at, onLocked = { if (again) unlocked(at, again = false, action) else message = adminProblem(ApiResult.UnlockRequired) }, action)
        })
    }

    /** [result] on the way to [onSaved]; false when it wants the unlock again. */
    fun written(result: SettingsWrite, onSaved: () -> Unit): Boolean {
        when (result) {
            SettingsWrite.Saved -> onSaved()
            SettingsWrite.NeedsPassword -> return false
            is SettingsWrite.Failed -> message = result.text
        }
        return true
    }

    fun go(to: SetupStep) {
        message = null
        step = to
    }

    val now = choices
    val asksFirst = now != null && leaveNeedsConfirm(start ?: now, now, finished = step == SetupStep.DONE)
    DisposableEffect(guard, asksFirst) {
        val asking: (() -> Unit) -> Unit = { go ->
            if (asksFirst) {
                leaving = go
            } else {
                state.over = true
                go()
            }
        }
        guard.ask = asking
        onDispose { if (guard.ask === asking) guard.ask = null }
    }
    BackHandler(enabled = step.back() != null) { step.back()?.let(::go) }

    if (now == null) {
        SettingsGroup {
            if (noAnswer) RowState("No answer", detail = NEEDS_SERVER, ok = false, action = "Try again") { attempt++ }
            else RowState("Reading the server's settings", busy = true)
        }
        return
    }

    if (step == SetupStep.DONE) {
        SettingsGroup {
            RowState(
                "All set",
                detail = "SkyWing Server looks for pictures on its own. Progress shows on the SkyWing Server page, under Server details.",
                ok = true, action = "Done", onAction = { guard.leave(onLeave) },
            )
        }
    } else {
        StepHead(step)
        when (step) {
            SetupStep.PERMISSION -> PermissionStep()
            SetupStep.KEYS -> KEY_SERVICES.forEach { (id, name) ->
                KeyGroup(
                    name,
                    saved = id in savedKeys,
                    test = keyTests[id],
                    typed = typedKeys[id].orEmpty(),
                    onType = { typedKeys[id] = it },
                    enabled = working == null,
                    busy = working == id,
                    note = "Without a ThePornDB key there are no scene pictures or movie posters.".takeIf { id == "tpdb" && id !in savedKeys },
                    onTest = {
                        message = null
                        work(id) {
                            keyTests[id] = actions.testKey(id)
                            true
                        }
                    },
                    onSave = { key ->
                        message = null
                        unlocked(id) {
                            val result = actions.saveKey(id, key)
                            if (result is ApiResult.Ok) {
                                typedKeys.remove(id)
                                keyTests.remove(id)
                                savedKeys = savedKeys + id
                                keyTests[id] = actions.testKey(id)
                            } else if (!wantsUnlock(result)) {
                                message = adminProblem(result)
                            }
                            !wantsUnlock(result)
                        }
                    },
                )
            }
            SetupStep.ORDER -> OrderStep(now) { choices = it }
            else -> PlacesStep(now, enabled = working == null) { choices = it }
        }
        message?.let {
            Text(
                it, style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp).semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        StepButtons(
            next = when (step) {
                SetupStep.PERMISSION -> "Allow and continue"
                SetupStep.PLACES -> "Save and finish"
                else -> "Next"
            },
            enabled = working == null,
            busy = working == THE_STEP,
            onBack = { step.back()?.let(::go) ?: guard.leave(onLeave) },
            onNext = {
                message = null
                when (step) {
                    // Not cleared on the way: the unlock may have something to say (a password not saved).
                    SetupStep.PERMISSION -> unlocked(THE_STEP) { written(actions.allow()) { step = SetupStep.KEYS } }
                    SetupStep.PLACES -> unlocked(THE_STEP) {
                        written(actions.finish(now)) {
                            // A question opened meanwhile has nothing left to ask.
                            leaving = null
                            step = SetupStep.DONE
                        }
                    }
                    else -> go(step.next())
                }
            },
        )
    }

    leaving?.let { leave ->
        AlertDialog(
            onDismissRequest = { leaving = null },
            title = { SettingsDialogTitle("Leave without saving your choices?") },
            text = { Text("The permission and any keys you saved stay.") },
            confirmButton = {
                TextButton(onClick = settingsClick {
                    leaving = null
                    guard.ask = null
                    state.over = true
                    leave()
                }) { Text("Leave") }
            },
            dismissButton = { TextButton(onClick = settingsClick { leaving = null }) { Text("Stay") } },
        )
    }
    // Last, so it opens over the rest.
    AdminUnlockDialog(flow)
}

/** Which step this is, in words and as four small marks. */
@Composable
private fun StepHead(step: SetupStep) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            repeat(4) { index ->
                val colour = if (index <= step.ordinal) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                Box(Modifier.weight(1f).height(4.dp).clip(CircleShape).background(colour))
            }
        }
        Text(setupStepLine(step), style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
    }
}

@Composable
private fun PermissionStep() {
    SettingsGroup(footer = "This needs the server's admin password.", divided = false) {
        Text(
            "SkyWing Server finds posters and portraits online. To do that it sends cleaned file and folder names, performer " +
                "names and file fingerprints to StashDB and ThePornDB. Never addresses, passwords or full paths.",
            style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(vertical = 6.dp),
        )
    }
}

/** One service's key on the server: how it is doing, a field for a new one, and the one button that fits. */
@Composable
private fun KeyGroup(
    name: String,
    saved: Boolean,
    test: ApiResult<KeyTestResult>?,
    typed: String,
    onType: (String) -> Unit,
    enabled: Boolean,
    busy: Boolean,
    note: String?,
    onTest: () -> Unit,
    onSave: (String) -> Unit,
) {
    val works = (test as? ApiResult.Ok)?.value?.ok
    SettingsGroup(footer = note, divided = false) {
        RowState(name, detail = keyStatusText(saved, test), ok = if (!saved || test == null) null else works == true, busy = busy)
        PasswordPillField(typed, onType, "$name key", Modifier.fillMaxWidth())
        val toSave = typed.isNotBlank()
        OutlinedButton(
            onClick = settingsClick { if (toSave) onSave(typed.trim()) else onTest() },
            enabled = enabled && (toSave || saved), shape = settingsActionShape(), modifier = Modifier.fillMaxWidth().height(48.dp),
        ) { Text(if (toSave) "Save and test" else "Test") }
    }
}

@Composable
private fun OrderStep(choices: SetupChoices, onChange: (SetupChoices) -> Unit) {
    SettingsGroup {
        RowPick(
            "People portraits: try first", listOf("StashDB", "ThePornDB"), if (choices.portraitsFirst == SceneMetadataSettings.TPDB) 1 else 0,
            note = "If the first has no picture, the other one is asked.",
        ) { index -> onChange(choices.copy(portraitsFirst = if (index == 1) SceneMetadataSettings.TPDB else SceneMetadataSettings.STASHDB)) }
        RowInfo("Scene pictures and movie posters", "ThePornDB", note = "StashDB also helps recognise scenes.")
    }
}

/** The width of a column of ticks: room for its heading on two lines, also in large text, and for a finger. */
@Composable
private fun tickColumn() = 76.dp * LocalDensity.current.fontScale.coerceIn(1f, 1.4f)

/** The kinds of folder down the side, the two pictures across, and the posters on videos. Not [enabled] while it is saved. */
@Composable
private fun PlacesStep(choices: SetupChoices, enabled: Boolean, onChange: (SetupChoices) -> Unit) {
    fun Set<String>.with(section: String, on: Boolean) = if (on) this + section else this - section
    SettingsGroup {
        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.weight(1f))
            listOf("Movie poster", "Portraits").forEach {
                Text(it, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center, modifier = Modifier.width(tickColumn()))
            }
        }
        FOLDER_SECTIONS.forEach { (section, label, note) ->
            Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(label, style = MaterialTheme.typography.bodyLarge)
                    Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TickCell("$label, movie poster", section in choices.movieSections, enabled) {
                    onChange(choices.copy(movieSections = choices.movieSections.with(section, it)))
                }
                TickCell("$label, portraits", section in choices.portraitSections, enabled) {
                    onChange(choices.copy(portraitSections = choices.portraitSections.with(section, it)))
                }
            }
        }
        SwitchRow("Scene posters on videos", null, choices.videoPosters, enabled) { onChange(choices.copy(videoPosters = it)) }
    }
}

@Composable
private fun TickCell(name: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Box(Modifier.width(tickColumn()), contentAlignment = Alignment.Center) {
        SkyCheckbox(checked, onChange, Modifier.size(48.dp).semantics { contentDescription = name }, enabled = enabled)
    }
}

/** Back and on, one size; their words go onto a second line in large text. The one that goes on shows while its work runs. */
@Composable
private fun StepButtons(next: String, enabled: Boolean, busy: Boolean, onBack: () -> Unit, onNext: () -> Unit) {
    val padding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
    Row(Modifier.fillMaxWidth().padding(top = 8.dp).height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        val size = Modifier.weight(1f).heightIn(min = 48.dp).fillMaxHeight()
        OutlinedButton(onClick = settingsClick(onBack), enabled = enabled, shape = settingsActionShape(), contentPadding = padding, modifier = size) {
            Text("Back")
        }
        Button(onClick = hapticClick(onNext), enabled = enabled, shape = settingsActionShape(), contentPadding = padding, modifier = size) {
            if (busy) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = LocalContentColor.current)
                Spacer(Modifier.width(8.dp))
            }
            Text(next, textAlign = TextAlign.Center)
        }
    }
}
