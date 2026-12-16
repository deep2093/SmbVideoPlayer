package com.deepak.videolibrary.ui

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** New feedback only for controls that didn't already call rememberHaptics or hapticClick. */
@Composable
internal fun settingsClick(action: () -> Unit): () -> Unit =
    if (LocalLibraryTheme.current.studio == null) action else hapticClick(action)

@Composable
internal fun settingsActionShape(): Shape =
    if (LocalLibraryTheme.current.studio == null) CircleShape else MaterialTheme.shapes.medium

/** Animate only the destination pane. The master list and keyboard focus keep their original owners. */
internal fun StudioStyle.settingsTransition(
    motion: Boolean,
    wide: Boolean,
    opening: Boolean,
    rtl: Boolean,
): ContentTransform {
    if (!motion) return EnterTransition.None togetherWith ExitTransition.None
    val duration = when (this) {
        StudioStyle.REDLINE -> 155
        StudioStyle.FIESTA, StudioStyle.SUGAR_POP -> 260
        else -> 210
    }
    val startScale = when (this) {
        StudioStyle.FIESTA -> 0.93f
        StudioStyle.SUGAR_POP -> 0.96f
        StudioStyle.REDLINE -> 1f
        else -> 0.985f
    }
    val direction = if (opening == rtl) -1 else 1
    val enter = fadeIn(tween(duration)) + scaleIn(tween(duration), initialScale = startScale)
    val exit = fadeOut(tween(duration / 2))
    if (wide) return enter togetherWith exit
    val slide = slideInHorizontally(tween(duration)) { direction * it / 6 }
    val retreat = slideOutHorizontally(tween(duration)) { -direction * it / 10 }
    return (enter + slide) togetherWith (exit + retreat)
}

/** Distinct marks for the four Settings groups. The title remains a single, discoverable heading. */
@Composable
internal fun StudioSettingsGroupLabel(title: String, modifier: Modifier) {
    val theme = LocalLibraryTheme.current
    val accent = theme.studioColor(SETTINGS_GROUPS.indexOf(title).coerceAtLeast(0))
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(9.dp).background(accent, MaterialTheme.shapes.extraSmall))
        Text(
            title, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.semantics { heading() },
            style = MaterialTheme.typography.headlineLarge.copy(fontSize = 16.sp, lineHeight = 22.sp),
        )
    }
}

/** Dialog labels use the same title treatment as the settings page without changing their button semantics. */
@Composable
internal fun SettingsDialogTitle(title: String) {
    if (LocalLibraryTheme.current.studio == null) {
        Text(title)
    } else {
        Text(
            title,
            modifier = Modifier.studioEnter(Unit).semantics { heading() },
            style = MaterialTheme.typography.headlineLarge.copy(fontSize = 22.sp, lineHeight = 28.sp),
        )
    }
}
