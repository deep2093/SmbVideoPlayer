package com.deepak.videolibrary.ui

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/** Return null to keep the stock bar, including Haze on older devices and the solid accessibility mode. */
@Composable
internal fun cinemaDropletSurface(
    shape: Shape,
    film: LiquidFilm,
    count: Int,
    inset: Dp,
    itemWidth: Dp,
): Modifier? {
    val settings = LocalGlassSettings.current
    val theme = LocalLibraryTheme.current
    if (Build.VERSION.SDK_INT < 33 || !theme.droplet || !theme.liquid || !theme.glass || !settings.glassOn ||
        theme.reduceTransparency || !settings.lensOn || count <= 0 || itemWidth <= 0.dp
    ) return null
    val lens = LocalLensGlass.current as? AndroidLensGlass ?: return null
    return lens.droplet(shape, film, count, inset, itemWidth, theme, settings.blurScale)
}

@RequiresApi(33)
@Composable
private fun AndroidLensGlass.droplet(
    shape: Shape,
    film: LiquidFilm,
    count: Int,
    inset: Dp,
    itemWidth: Dp,
    theme: LibraryTheme,
    /** The Blur slider (1 where it starts): the drop keeps the covers' detail at 1 and softens them as it rises. */
    blurScale: Float,
): Modifier? {
    // An OEM shader compiler can reject a program. Let glassChrome take over in that case.
    val shader = remember {
        try { RuntimeShader(CINEMA_DROPLET_SHADER) } catch (_: IllegalArgumentException) { null }
    } ?: return null
    val layer = rememberGraphicsLayer()
    var origin by remember { mutableStateOf(Offset.Zero) }
    val tint = lensTint(theme)
    val shadow = Color.Black.copy(alpha = if (theme.light) 0.18f else 0.6f)
    return Modifier
        .shadow(20.dp, shape, ambientColor = shadow, spotColor = shadow)
        .clip(shape)
        .onGloballyPositioned { origin = it.positionInRoot() }
        .drawWithCache {
            val margin = inset.toPx()
            val tab = itemWidth.toPx()
            val height = size.height - margin * 2f
            if (height <= 0f || size.width <= 0f) return@drawWithCache onDrawWithContent { drawContent() }
            val rtl = layoutDirection == LayoutDirection.Rtl
            // Leave enough cover detail for the clear lens to bend: 2.75dp where the Blur slider starts. (The package
            // was written for Clear or Tinted; this branch has Tint and Blur sliders in their place.)
            val blur = (minOf(theme.blurRadius, 2.75.dp).toPx() * blurScale).coerceAtLeast(1f)
            val frost = RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP)
            shader.setFloatUniform("boundsPx", size.width, size.height)
            shader.setFloatUniform("dp", 1.dp.toPx())
            shader.setFloatUniform("filmTint", tint.red, tint.green, tint.blue, tint.alpha)
            shader.setFloatUniform("day", if (theme.light) 1f else 0f)
            shader.setFloatUniform("chroma", theme.lensSaturation)
            var lastX = Float.NaN
            var lastSwell = Float.NaN
            onDrawWithContent {
                // During collapse the full row is start-aligned and clipped. Keep the drop inside the
                // shrinking capsule until it is centred under the single remaining tab.
                val half = size.width * 0.5f
                val start = minOf(half, margin + tab * 0.5f)
                val along = (start + tab * film.position.coerceIn(0f, count - 1f)).coerceIn(start, size.width - start)
                val x = if (rtl) size.width - along else along
                val swell = film.swell.value.coerceIn(0f, 1.2f)
                // Android snapshots uniforms into the effect. Scrolling the library alone can reuse it.
                if (x != lastX || swell != lastSwell) {
                    val rx = minOf(tab * (0.5f + 0.045f * swell), minOf(x, size.width - x) - 1.dp.toPx())
                    val ry = minOf(height * (0.5f + 0.065f * swell), size.height * 0.5f - 1.dp.toPx())
                    shader.setFloatUniform("drop", x, maxOf(rx, 1f), maxOf(ry, 1f), swell)
                    val lens = RenderEffect.createRuntimeShaderEffect(shader, "content")
                    layer.renderEffect = RenderEffect.createChainEffect(lens, frost).asComposeRenderEffect()
                    lastX = x
                    lastSwell = swell
                }
                // Reuse AppRoot's recorded library once. Neither labels nor the player enter the shader.
                layer.record {
                    translate(sourceOrigin.x - origin.x, sourceOrigin.y - origin.y) { drawLayer(sourceLayer) }
                }
                drawLayer(layer)
                drawContent()
            }
        }
        .touchLight(peakAlpha = if (theme.light) 0.30f else 0.16f)
}

/**
 * A capsule is the sweep of a circle along a line. Its distance vector gives both the surface normal
 * and the depth in one calculation. Both lenses bend a single backdrop sample. Highlights go over
 * the tint, so switching to Tinted cannot wash them out. All colour operations use premultiplied alpha.
 */
internal const val CINEMA_DROPLET_SHADER = """
uniform shader content;
uniform float2 boundsPx;
uniform float dp;
uniform float4 filmTint;
uniform float day;
uniform float chroma;
uniform float4 drop; // centre x, horizontal and vertical half-extents, press amount

float3 capsule(float2 p, float2 h) {
    float r = min(h.x, h.y);
    float2 stem = h - float2(r);
    float2 v = p - clamp(p, -stem, stem);
    float d = length(v);
    return float3(v / max(d, 0.001), r - d);
}

// The curved meniscus folds a narrow strip of the image back towards the centre.
float2 bend(float3 s, float radius) {
    float u = 1.0 - clamp(s.z / max(radius, 0.001), 0.0, 1.0);
    return s.xy * (0.78 * radius * u * u * u);
}

float4 over(float4 base, float3 rgb, float a) {
    return base * (1.0 - a) + float4(rgb * a, a);
}

// A bright window above the left shoulder and a smaller reflected arc diagonally opposite.
float4 polish(float4 base, float3 s, float along, float strength) {
    float d = max(s.z / dp, 0.0);
    float facing = dot(s.xy, float2(-0.6, -0.8));
    float key = smoothstep(0.64, 1.0, facing - 0.12 * along);
    float bounce = smoothstep(0.73, 1.0, -facing + 0.09 * along);
    float rim = 1.0 - smoothstep(0.25, 1.18, d);
    float bevel = 1.0 - smoothstep(0.0, 5.4, d);
    float seam = smoothstep(0.45, 1.55, d) * (1.0 - smoothstep(1.55, 4.4, d));
    float glint = 1.0 - smoothstep(0.0, 1.35, abs(d - 2.25));
    float shade = seam * (0.21 + 0.015 * day) * (1.0 - 0.85 * key);
    base = over(base, float3(0.024, 0.039, 0.075), shade * strength);
    float window = smoothstep(0.91, 0.997, dot(s.xy, float2(-0.54, -0.842)));
    float arc = 1.0 - smoothstep(0.0, 1.65, abs(d - 2.55));
    float shine = rim * (0.19 + 0.59 * key + 0.50 * bounce)
                + bevel * (0.04 + 0.17 * key) + glint * 0.46 * bounce
                + window * arc * 0.56;
    return over(base, float3(1.0), min(0.98, shine * strength));
}

half4 main(float2 xy) {
    float2 halfBar = boundsPx * 0.5;
    float2 p = xy - halfBar;
    float2 q = xy - float2(drop.x, halfBar.y);
    float3 bar = capsule(p, halfBar);
    float3 bead = capsule(q, drop.yz);
    float inside = smoothstep(-0.6, 0.6, bead.z);
    float2 uv = halfBar + p * 0.974 - bend(bar, min(halfBar.x, halfBar.y));
    uv -= inside * (q * 0.115 + bend(bead, min(drop.y, drop.z)));
    float4 src = content.eval(clamp(uv, float2(0.5), boundsPx - float2(0.5)));
    float grey = dot(src.rgb, float3(0.2126, 0.7152, 0.0722));
    src.rgb = clamp(mix(float3(grey), src.rgb, chroma), float3(0.0), float3(src.a));
    // Thin out the clear film near the two curves to bring refracted colour up to the rim.
    float edge = 1.0 - smoothstep(0.5, 7.0, min(bar.z, abs(bead.z)) / dp);
    float clear = 1.0 - smoothstep(0.70, 0.89, filmTint.a);
    float4 glass = over(src, filmTint.rgb, filmTint.a * (1.0 - 0.52 * clear * edge));

    // Keep a dark field under white type on bright covers, away from the reflective perimeter.
    float core = smoothstep(2.0, 10.0, bar.z / dp);
    float contrast = (1.0 - day) * smoothstep(0.30, 0.88, grey) * core;
    glass.rgb *= 1.0 - contrast * 0.55;
    glass = polish(glass, bar, p.x / halfBar.x, 1.0);
    float distanceDp = bead.z / dp;
    float shadow = smoothstep(-4.0, 0.0, distanceDp) * (1.0 - inside);
    glass = over(glass, float3(0.02, 0.035, 0.08), shadow * (0.14 + 0.10 * day));
    if (inside > 0.0) {
        float vertical = q.y / drop.z;
        float crown = smoothstep(0.46, 1.0, -vertical);
        float pool = smoothstep(0.52, 1.0, vertical);
        float wash = mix(0.125, 0.37, day) + crown * 0.16 + pool * 0.09 + drop.w * 0.04;
        glass = over(glass, float3(0.965, 0.99, 1.0), inside * wash);
        // A concentrated band of light on the far side, just inside the glossy edge.
        float caustic = 1.0 - smoothstep(0.0, 1.9, abs(distanceDp - 3.9));
        float farSide = smoothstep(0.77, 1.0, dot(bead.xy, float2(0.46, 0.888)));
        glass = over(glass, float3(0.75, 0.93, 1.0), 0.34 * caustic * farSide);
        glass = polish(glass, bead, q.x / drop.y, inside * (1.17 + 0.20 * drop.w));
    }
    return half4(glass);
}
"""
