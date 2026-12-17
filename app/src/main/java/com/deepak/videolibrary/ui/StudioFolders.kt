package com.deepak.videolibrary.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/** Holds the same long-press tabs as the original pager, including any hidden or renamed tabs. */
@Composable
internal fun FolderModeTabs(page: Int, content: @Composable () -> Unit) {
    val theme = LocalLibraryTheme.current
    val style = theme.studio
    if (style == null) {
        TabRow(
            selectedTabIndex = page,
            containerColor = MaterialTheme.colorScheme.background,
            contentColor = MaterialTheme.colorScheme.onSurface,
            tabs = content,
        )
        return
    }
    val pop = style == StudioStyle.SUGAR_POP
    val fiesta = style == StudioStyle.FIESTA
    if ((pop || fiesta) && LocalConfiguration.current.screenHeightDp >= 600) {
        val ink = MaterialTheme.colorScheme.onSurface
        val paint = theme.studioColor(0)
        val shadow = with(LocalDensity.current) { Offset(0f, 3.dp.toPx()) }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 6.dp).studioEnter(style),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("My folders", modifier = Modifier.weight(1f), color = ink,
                style = MaterialTheme.typography.headlineLarge.copy(
                    fontSize = 35.sp, lineHeight = 40.sp, shadow = Shadow(paint, shadow, 0f),
                ),
            )
            val spin by animateFloatAsState(
                if (LocalStudioMotion.current) page * 45f + 12f else 12f,
                if (LocalStudioMotion.current) spring(dampingRatio = 0.6f, stiffness = 160f) else snap(),
                label = "Folder flower",
            )
            val fill = if (pop) Color(0xFFFFD333) else theme.studioColor(2)
            val face = studioInk(fill)
            Canvas(Modifier.size(51.dp).graphicsLayer { rotationZ = spin }) {
                val u = size.minDimension / 80f
                repeat(8) { i ->
                    rotate(i * 45f) {
                        drawCircle(Color.White, 15 * u, center.copy(y = 17 * u))
                    }
                }
                repeat(8) { i ->
                    rotate(i * 45f) { drawCircle(fill, 12 * u, center.copy(y = 17 * u)) }
                }
                drawCircle(fill, 22 * u)
                // Rotate only the petals when switching tabs.
                rotate(12f - spin) {
                    for (x in listOf(33f, 47f)) {
                        drawLine(face, Offset(x * u, 32 * u), Offset(x * u, 38 * u), 5 * u, StrokeCap.Round)
                    }
                    drawArc(face, 18f, 144f, false, Offset(27 * u, 33 * u), Size(26 * u, 22 * u),
                        style = Stroke(3.2f * u, cap = StrokeCap.Round))
                }
            }
        }
    }
    val outline = if (style == StudioStyle.REDLINE) MaterialTheme.shapes.small else CircleShape
    val track = if (pop && theme.light) Color.White else MaterialTheme.colorScheme.surfaceContainerHigh
    TabRow(
        selectedTabIndex = page,
        modifier = Modifier.padding(horizontal = PAGE_MARGIN, vertical = 4.dp).clip(outline),
        containerColor = track, contentColor = MaterialTheme.colorScheme.onSurface,
        indicator = {}, divider = {}, tabs = content,
    )
}

private val SlantedTab = GenericShape { size, _ ->
    val s = minOf(size.width * .08f, size.height * .12f)
    moveTo(s, 0f)
    lineTo(size.width, 0f)
    lineTo(size.width - s, size.height)
    lineTo(0f, size.height)
    close()
}

@Composable
internal fun folderTabFill(): Color = when (LocalLibraryTheme.current.studio) {
    StudioStyle.SUGAR_POP -> MaterialTheme.colorScheme.onSurface
    else -> MaterialTheme.colorScheme.primary
}

@Composable
internal fun Modifier.folderTab(selected: Boolean): Modifier {
    val style = LocalLibraryTheme.current.studio ?: return this
    val print = style == StudioStyle.REDLINE
    val shape = if (print) SlantedTab else CircleShape
    val fill = folderTabFill()
    val scale by animateFloatAsState(
        if (selected) 1f else .92f,
        if (LocalStudioMotion.current) spring(dampingRatio = .65f, stiffness = 450f) else snap(),
        label = "Folder tab",
    )
    return this.padding(4.dp)
        .graphicsLayer { scaleX = scale; scaleY = scale }
        .then(if (print) Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, shape) else Modifier)
        .background(if (selected) fill else Color.Transparent, shape)
}

/** A real folder pocket with room for the name at larger font sizes and a mirrored tab in RTL. */
private val Pocket = GenericShape { size, direction ->
    val w = size.width
    val h = size.height
    val r = minOf(w * 0.11f, h * .23f)
    val step = r * .73f
    fun x(p: Float) = if (direction == LayoutDirection.Rtl) w - p else p
    moveTo(x(0f), r)
    quadraticTo(x(0f), 0f, x(r), 0f)
    lineTo(x(.31f * w), 0f)
    cubicTo(x(w * .42f), 0f, x(w * .39f), step, x(w * .50f), step)
    lineTo(x(w - r), step)
    quadraticTo(x(w), step, x(w), step + r)
    lineTo(x(w), h - r)
    quadraticTo(x(w), h, x(w - r), h)
    lineTo(x(r), h)
    quadraticTo(x(0f), h, x(0f), h - r)
    close()
}

/**
 * A pocket's two side covers. One primary cover remains the source of truth; side sleeves are decorative when no other
 * covers are available. Reads do not start for cards flicking through the viewport. A hidden item, cover override or
 * server change may leave the primary filename unchanged, so [sleeveKey] (the grid's cover key: its server, item
 * counts and artwork revisions) asks for them again.
 *
 * The sleeves showing stay until the next ones are read: that key moves with every thumbnail made while a scan runs,
 * and emptying them first made every pocket blink (owner, 2026-12-16: "check this if its flicker fix it").
 */
@Composable
internal fun rememberSleeves(cover: File?, sleeveKey: Any?, sideCovers: (suspend () -> List<File>)?): List<File> {
    var read by remember { mutableStateOf(emptyList<File>()) }
    val latest by rememberUpdatedState(sideCovers)
    LaunchedEffect(cover, sleeveKey, sideCovers != null) {
        if (cover == null || sideCovers == null) {
            read = emptyList()
            return@LaunchedEffect
        }
        delay(150)
        read = try {
            latest?.invoke().orEmpty().distinct()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // A detached server or missing thumbnail must never prevent opening a folder.
            emptyList()
        }
    }
    // Never the main cover twice, a cover that has just changed included.
    return remember(read, cover) { read.filterNot { it == cover }.take(2) }
}

@Composable
internal fun StudioFolderPocket(
    cover: File?,
    aspect: Float,
    pressed: Boolean,
    fill: Color,
    sleeveKey: Any?,
    sideCovers: (suspend () -> List<File>)?,
    caption: @Composable () -> Unit,
) {
    val sides = rememberSleeves(cover, sleeveKey, sideCovers)
    val motion = LocalStudioMotion.current
    val fan by animateFloatAsState(
        if (motion && pressed) 1f else 0f,
        if (motion) spring(dampingRatio = .6f, stiffness = 490f) else snap(),
        label = "Cover fan",
    )
    val back = lerp(fill, Color.Black, .22f)
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 3.dp, vertical = 4.dp)
            .drawBehind {
                val top = minOf(size.height * .17f, 24.dp.toPx())
                val r = minOf(18.dp.toPx(), size.width * .11f)
                drawRoundRect(back, Offset(0f, top), Size(size.width, size.height - top), CornerRadius(r))
            },
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(if (aspect < 1f) 1.04f else 2.25f), contentAlignment = Alignment.BottomCenter) {
            for (side in listOf(-1, 1, 0)) {
                val picture = if (side == 0) cover else sides.getOrNull(if (side < 0) 0 else 1)
                val sleeve = RoundedCornerShape(9.dp)
                Box(
                    Modifier.fillMaxWidth(.41f).fillMaxHeight(.96f)
                        .graphicsLayer {
                            rotationZ = if (side == 0) -2f else side * (11f + 4f * fan)
                            translationX = side * size.width * (.54f + .055f * fan)
                            translationY = (if (side == 0) -.045f * fan else .14f) * size.height
                        }
                        .shadow(3.dp, sleeve).clip(sleeve)
                        .background(lerp(fill, Color.White, if (side < 0) .27f else .60f))
                        .border(2.dp, Color.White, sleeve),
                    contentAlignment = Alignment.Center,
                ) {
                    if (picture != null) {
                        key(picture) { FileImage(picture, Modifier.fillMaxSize()) }
                    } else {
                        Icon(if (side == 0) Icons.Filled.Folder else Icons.Filled.Star, null,
                            Modifier.size(20.dp), tint = studioInk(fill).copy(alpha = .67f))
                    }
                }
            }
        }
        Box(
            Modifier.fillMaxWidth().shadow(3.dp, Pocket)
                .background(fill, Pocket).padding(start = 4.dp, end = 3.dp, top = 15.dp, bottom = 5.dp),
        ) { caption() }
    }
}
