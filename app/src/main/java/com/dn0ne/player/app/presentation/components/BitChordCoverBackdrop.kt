package com.dn0ne.player.app.presentation.components

import android.content.Context
import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.graphics.ColorUtils
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.random.Random

@Immutable
class ArtworkMesh internal constructor(internal val image: ImageBitmap)

@Immutable
data class ResolvedArtworkBackdrop(
    val uri: String,
    val mesh: ArtworkMesh,
    val fullBlur: ImageBitmap,
    val topLuminance: Float = 0f,
    val overallLuminance: Float = 0f,
)

val LocalAlbumCoverBackdropActive = compositionLocalOf { false }
val LocalResolvedArtworkBackdrop = compositionLocalOf<ResolvedArtworkBackdrop?> { null }
val LocalArtworkBackdropDarkTheme = compositionLocalOf { true }

private const val MESH_PX = 120
private const val MESH_GRID = 6
private const val MESH_TEX = 32
private const val MESH_BLUR_RADIUS = 1
private const val MESH_BLUR_PASSES = 3
private const val MESH_FADE_MS = 900
private const val MESH_VIBRANCE = 1.12f
private const val MESH_FLOOR = 0.045f

private const val FULL_BLUR_SOURCE_PX = 128
private const val FULL_BLUR_PASSES = 2
private const val FADE_CURVE_STOPS = 12

private val FallbackBackdrop = Color(0xFF121212)

private val meshCache = LruCache<String, ArtworkMesh>(48)
private val fullBlurCache = LruCache<String, ImageBitmap>(16)
private val luminanceCache = LruCache<String, Pair<Float, Float>>(48)

/**
 * Resolves both BitChord's [ArtworkMesh] (for the main player screen) and
 * [fullBlur] (for the track list screen) from the first URI in [candidateUris]
 * that loads a valid bitmap (current track first, then latest played fallbacks).
 */
suspend fun resolveArtworkBackdrop(
    context: Context,
    candidateUris: List<String>,
): ResolvedArtworkBackdrop? = withContext(Dispatchers.IO) {
    val loader = context.imageLoader
    val seen = HashSet<String>()
    for (uri in candidateUris) {
        if (uri.isBlank() || !seen.add(uri)) continue
        val cachedMesh = meshCache.get(uri)
        val cachedBlur = fullBlurCache.get(uri)
        val cachedLum = luminanceCache.get(uri)
        if (cachedMesh != null && cachedBlur != null && cachedLum != null) {
            return@withContext ResolvedArtworkBackdrop(
                uri = uri,
                mesh = cachedMesh,
                fullBlur = cachedBlur,
                topLuminance = cachedLum.first,
                overallLuminance = cachedLum.second,
            )
        }

        val bitmap = runCatching {
            val request = ImageRequest.Builder(context)
                .data(uri)
                .size(FULL_BLUR_SOURCE_PX)
                .allowHardware(false)
                .build()
            val raw = loader.execute(request).image?.toBitmap() ?: return@runCatching null
            if (raw.width < 2 || raw.height < 2 || raw.isRecycled) return@runCatching null
            if (raw.config == Bitmap.Config.HARDWARE) {
                raw.copy(Bitmap.Config.ARGB_8888, false)
            } else raw
        }.getOrNull() ?: continue

        val computed = withContext(Dispatchers.Default) {
            val mesh = cachedMesh ?: meshOf(bitmap, uri.hashCode())
            val fullBlur = cachedBlur ?: fullBlurOf(bitmap)
            val lum = cachedLum ?: measureLuminance(bitmap)
            if (mesh != null && fullBlur != null) {
                ResolvedArtworkBackdrop(
                    uri = uri,
                    mesh = mesh,
                    fullBlur = fullBlur,
                    topLuminance = lum.first,
                    overallLuminance = lum.second,
                )
            } else null
        }

        if (computed != null) {
            meshCache.put(uri, computed.mesh)
            fullBlurCache.put(uri, computed.fullBlur)
            luminanceCache.put(uri, computed.topLuminance to computed.overallLuminance)
            return@withContext computed
        }
    }
    null
}

/**
 * BitChord's seam-anchored mesh backdrop for the main player screen.
 * Row 0 holds the cover's exact bottom edge colors at [seam] so the feathered
 * full-bleed album cover above melts seamlessly into the lower half.
 */
@Composable
fun ArtworkMeshBackdrop(
    mesh: ArtworkMesh?,
    isDarkTheme: Boolean,
    seam: () -> Dp,
    modifier: Modifier = Modifier,
    fallback: Color = FallbackBackdrop,
    overallLuminance: Float = LocalResolvedArtworkBackdrop.current?.overallLuminance ?: 0f,
) {
    var shown by remember { mutableStateOf(mesh) }
    var incoming by remember { mutableStateOf<ArtworkMesh?>(null) }
    val fade = remember { Animatable(0f) }

    LaunchedEffect(mesh) {
        incoming?.let { shown = it }
        incoming = null
        val current = shown
        if (mesh === current) return@LaunchedEffect
        if (current == null || mesh == null) {
            shown = mesh
            return@LaunchedEffect
        }
        incoming = mesh
        fade.snapTo(0f)
        fade.animateTo(1f, tween(MESH_FADE_MS, easing = FastOutSlowInEasing))
        shown = mesh
        incoming = null
    }

    val extraDarken = remember(isDarkTheme, overallLuminance) {
        if (isDarkTheme) {
            ((overallLuminance - 0.42f) / 0.58f).coerceIn(0f, 1f) * 0.28f
        } else 0f
    }

    val scrimBrush = remember(isDarkTheme, extraDarken) {
        if (isDarkTheme) {
            Brush.verticalGradient(
                0f to Color.Black.copy(alpha = (0.08f + extraDarken).coerceAtMost(0.65f)),
                0.6f to Color.Black.copy(alpha = (0.22f + extraDarken).coerceAtMost(0.70f)),
                1f to Color.Black.copy(alpha = (0.36f + extraDarken).coerceAtMost(0.76f)),
            )
        } else {
            Brush.verticalGradient(
                0f to Color.White.copy(alpha = 0.08f),
                0.55f to Color.White.copy(alpha = 0.24f),
                1f to Color.White.copy(alpha = 0.38f),
            )
        }
    }

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .background(fallback),
    ) {
        val seamY = seam().toPx().coerceIn(0f, size.height)
        shown?.let { drawMesh(it, seamY, alpha = 1f) }
        incoming?.let { drawMesh(it, seamY, alpha = fade.value) }
        drawRect(brush = scrimBrush)
    }
}

private fun DrawScope.drawMesh(mesh: ArtworkMesh, seamY: Float, alpha: Float) {
    if (alpha <= 0.001f) return
    val image = mesh.image
    val width = size.width.roundToInt()

    if (seamY > 0.5f) {
        drawImage(
            image = image,
            srcOffset = IntOffset.Zero,
            srcSize = IntSize(image.width, 1),
            dstOffset = IntOffset.Zero,
            dstSize = IntSize(width, seamY.roundToInt()),
            alpha = alpha,
            filterQuality = FilterQuality.Low,
        )
    }

    drawImage(
        image = image,
        srcOffset = IntOffset.Zero,
        srcSize = IntSize(image.width, image.height),
        dstOffset = IntOffset(0, seamY.roundToInt()),
        dstSize = IntSize(width, (size.height - seamY).roundToInt()),
        alpha = alpha,
        filterQuality = FilterQuality.Low,
    )
}

/**
 * BitChord's pre-blurred full-cover backdrop for the track list screen.
 * One 128px box-blurred bitmap drawn with ContentScale.Crop and a readability scrim.
 */
@Composable
fun FullArtworkBlurBackdrop(
    image: ImageBitmap?,
    isDarkTheme: Boolean,
    fallbackColor: Color,
    modifier: Modifier = Modifier,
    overallLuminance: Float = LocalResolvedArtworkBackdrop.current?.overallLuminance ?: 0f,
) {
    val extraDarken = remember(isDarkTheme, overallLuminance) {
        if (isDarkTheme) {
            ((overallLuminance - 0.42f) / 0.58f).coerceIn(0f, 1f) * 0.28f
        } else 0f
    }
    val scrimBrush = remember(isDarkTheme, extraDarken) {
        if (isDarkTheme) {
            Brush.verticalGradient(
                0f to Color.Black.copy(alpha = (0.18f + extraDarken).coerceAtMost(0.68f)),
                0.55f to Color.Black.copy(alpha = (0.26f + extraDarken).coerceAtMost(0.72f)),
                1f to Color.Black.copy(alpha = (0.38f + extraDarken).coerceAtMost(0.78f)),
            )
        } else {
            Brush.verticalGradient(
                0f to Color.White.copy(alpha = 0.28f),
                0.55f to Color.White.copy(alpha = 0.38f),
                1f to Color.White.copy(alpha = 0.48f),
            )
        }
    }

    Box(modifier = modifier.fillMaxSize().background(fallbackColor)) {
        Crossfade(
            targetState = image,
            animationSpec = tween(durationMillis = 360, easing = FastOutSlowInEasing),
            label = "full-artwork-blur-crossfade",
            modifier = Modifier.fillMaxSize(),
        ) { target ->
            if (target != null) {
                val painter = remember(target) { BitmapPainter(target) }
                Image(
                    painter = painter,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(scrimBrush)
        )
    }
}

/**
 * BitChord's feather mask: smoothly melts the lower [bottomFraction] (and optional
 * upper [topFraction]) of the full-bleed album cover into the [ArtworkMeshBackdrop].
 */
fun Modifier.artworkBottomFade(
    fraction: Float = 0.44f,
    topFraction: Float = 0f,
): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        if (topFraction > 0f) {
            val topEnd = topFraction.coerceIn(0.05f, 0.45f)
            drawRect(
                brush = Brush.verticalGradient(
                    colorStops = Array(FADE_CURVE_STOPS + 1) { i ->
                        val t = i / FADE_CURVE_STOPS.toFloat()
                        t to Color.Black.copy(alpha = smootherStep(t))
                    },
                    startY = 0f,
                    endY = size.height * topEnd,
                ),
                blendMode = BlendMode.DstIn,
            )
        }
        drawRect(
            brush = Brush.verticalGradient(
                colorStops = Array(FADE_CURVE_STOPS + 1) { i ->
                    val t = i / FADE_CURVE_STOPS.toFloat()
                    t to Color.Black.copy(alpha = 1f - smootherStep(t))
                },
                startY = size.height * (1f - fraction.coerceIn(0.05f, 0.9f)),
                endY = size.height,
            ),
            blendMode = BlendMode.DstIn,
        )
    }

private fun smootherStep(t: Float): Float {
    val x = t.coerceIn(0f, 1f)
    return x * x * x * (x * (x * 6f - 15f) + 10f)
}

private fun measureLuminance(source: Bitmap): Pair<Float, Float> {
    val width = source.width
    val height = source.height
    if (width < 1 || height < 1) return 0f to 0f
    val line = IntArray(width)
    val topEndY = (height * 0.28f).roundToInt().coerceIn(1, height)
    var topSum = 0.0
    var topCount = 0
    var totalSum = 0.0
    var totalCount = 0
    val stepY = (height / 48).coerceAtLeast(1)
    val stepX = (width / 48).coerceAtLeast(1)
    var y = 0
    while (y < height) {
        source.getPixels(line, 0, width, 0, y, width, 1)
        var x = 0
        while (x < width) {
            val p = line[x]
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            val lum = (0.2126 * r + 0.7152 * g + 0.0722 * b) / 255.0
            totalSum += lum
            totalCount++
            if (y < topEndY) {
                topSum += lum
                topCount++
            }
            x += stepX
        }
        y += stepY
    }
    val topLum = if (topCount > 0) (topSum / topCount).toFloat() else 0f
    val overallLum = if (totalCount > 0) (totalSum / totalCount).toFloat() else 0f
    return topLum.coerceIn(0f, 1f) to overallLum.coerceIn(0f, 1f)
}

private fun fullBlurOf(source: Bitmap): ImageBitmap? {
    val width = source.width
    val height = source.height
    if (width < 2 || height < 2) return null
    val pixels = IntArray(width * height)
    source.getPixels(pixels, 0, width, 0, 0, width, height)
    val scratch = IntArray(pixels.size)
    val radius = (minOf(width, height) / 16).coerceAtLeast(2)
    repeat(FULL_BLUR_PASSES) {
        boxBlurPass(pixels, scratch, width, height, radius, horizontal = true)
        boxBlurPass(scratch, pixels, width, height, radius, horizontal = false)
    }
    for (i in pixels.indices) {
        pixels[i] = pixels[i].lifted()
    }
    return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888).asImageBitmap()
}

private fun meshOf(source: Bitmap, seed: Int): ArtworkMesh? {
    val width = source.width
    val height = source.height
    if (width < 1 || height < 1) return null

    val cols = MESH_GRID.coerceAtMost(width)
    val rows = MESH_GRID.coerceAtMost(height)
    val cells = rows * cols
    val red = LongArray(cells)
    val green = LongArray(cells)
    val blue = LongArray(cells)
    val count = IntArray(cells)
    val line = IntArray(width)

    val rowStep = (height / MESH_PX).coerceAtLeast(1)
    val colStep = (width / MESH_PX).coerceAtLeast(1)
    var y = 0
    while (y < height) {
        source.getPixels(line, 0, width, 0, y, width, 1)
        // Flip top-to-bottom so row 0 is literally the cover's bottom edge.
        val rowBase = ((height - 1 - y) * rows / height) * cols
        var x = 0
        while (x < width) {
            val cell = rowBase + x * cols / width
            val pixel = line[x]
            red[cell] += (pixel shr 16) and 0xFF
            green[cell] += (pixel shr 8) and 0xFF
            blue[cell] += pixel and 0xFF
            count[cell]++
            x += colStep
        }
        y += rowStep
    }

    val grid = IntArray(cells) { cell ->
        val n = count[cell].coerceAtLeast(1)
        argb((red[cell] / n).toInt(), (green[cell] / n).toInt(), (blue[cell] / n).toInt()).lifted()
    }
    val texels = grid.rotatedBelowSeam(cols, rows, seed).resampled(cols, rows, MESH_TEX)
    val scratch = IntArray(texels.size)
    repeat(MESH_BLUR_PASSES) {
        boxBlurPass(texels, scratch, MESH_TEX, MESH_TEX, MESH_BLUR_RADIUS, horizontal = true)
        boxBlurPass(scratch, texels, MESH_TEX, MESH_TEX, MESH_BLUR_RADIUS, horizontal = false)
    }
    return ArtworkMesh(Bitmap.createBitmap(texels, MESH_TEX, MESH_TEX, Bitmap.Config.ARGB_8888).asImageBitmap())
}

private fun IntArray.rotatedBelowSeam(cols: Int, rows: Int, seed: Int): IntArray {
    if (rows <= 1) return this
    val random = Random(seed)
    val mirror = random.nextBoolean()
    val shift = random.nextInt(cols)
    val out = copyOf()
    for (row in 1 until rows) {
        val base = row * cols
        for (x in 0 until cols) {
            val src = if (mirror) cols - 1 - x else x
            out[base + x] = this[base + (src + shift) % cols]
        }
    }
    return out
}

private fun IntArray.resampled(cols: Int, rows: Int, size: Int): IntArray {
    val out = IntArray(size * size)
    for (ty in 0 until size) {
        val fy = (ty + 0.5f) / size * rows - 0.5f
        val y0 = floor(fy).toInt().coerceIn(0, rows - 1)
        val y1 = (y0 + 1).coerceAtMost(rows - 1)
        val wy = smoothstep(fy - y0)
        for (tx in 0 until size) {
            val fx = (tx + 0.5f) / size * cols - 0.5f
            val x0 = floor(fx).toInt().coerceIn(0, cols - 1)
            val x1 = (x0 + 1).coerceAtMost(cols - 1)
            val wx = smoothstep(fx - x0)
            val top = lerpArgb(this[y0 * cols + x0], this[y0 * cols + x1], wx)
            val bottom = lerpArgb(this[y1 * cols + x0], this[y1 * cols + x1], wx)
            out[ty * size + tx] = lerpArgb(top, bottom, wy)
        }
    }
    return out
}

private fun boxBlurPass(
    source: IntArray,
    target: IntArray,
    width: Int,
    height: Int,
    radius: Int,
    horizontal: Boolean,
) {
    val major = if (horizontal) width else height
    val minor = if (horizontal) height else width
    val window = radius * 2 + 1
    repeat(minor) { fixed ->
        var red = 0
        var green = 0
        var blue = 0
        fun pixel(at: Int): Int {
            val position = at.coerceIn(0, major - 1)
            return if (horizontal) source[fixed * width + position]
            else source[position * width + fixed]
        }
        for (offset in -radius..radius) {
            val color = pixel(offset)
            red += color shr 16 and 0xFF
            green += color shr 8 and 0xFF
            blue += color and 0xFF
        }
        repeat(major) { moving ->
            val index = if (horizontal) fixed * width + moving else moving * width + fixed
            target[index] = argb(
                (red + window / 2) / window,
                (green + window / 2) / window,
                (blue + window / 2) / window,
            )
            val leaving = pixel(moving - radius)
            val entering = pixel(moving + radius + 1)
            red += (entering shr 16 and 0xFF) - (leaving shr 16 and 0xFF)
            green += (entering shr 8 and 0xFF) - (leaving shr 8 and 0xFF)
            blue += (entering and 0xFF) - (leaving and 0xFF)
        }
    }
}

private fun smoothstep(t: Float): Float {
    val x = t.coerceIn(0f, 1f)
    return x * x * (3f - 2f * x)
}

private fun lerpArgb(from: Int, to: Int, t: Float): Int {
    if (t <= 0f) return from
    if (t >= 1f) return to
    fun channel(shift: Int): Int {
        val a = (from shr shift) and 0xFF
        val b = (to shr shift) and 0xFF
        return (a + ((b - a) * t)).roundToInt().coerceIn(0, 255)
    }
    return argb(channel(16), channel(8), channel(0))
}

private fun argb(red: Int, green: Int, blue: Int): Int =
    (0xFF shl 24) or (red shl 16) or (green shl 8) or blue

private fun Int.lifted(): Int {
    val hsl = FloatArray(3).also { ColorUtils.colorToHSL(this, it) }
    hsl[1] = (hsl[1] * MESH_VIBRANCE).coerceAtMost(1f)
    hsl[2] = hsl[2].coerceAtLeast(MESH_FLOOR)
    return ColorUtils.HSLToColor(hsl)
}
