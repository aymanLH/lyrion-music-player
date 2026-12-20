package com.dn0ne.player.app.presentation.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.util.LruCache
import androidx.annotation.RequiresApi
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.request.transformations
import coil3.size.Size as CoilSize
import coil3.toBitmap
import coil3.transform.Transformation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sin

val LocalBlurredCoverActive = compositionLocalOf { false }
val LocalBlurredCoverBitmap = compositionLocalOf<Bitmap?> { null }
val LocalBlurredCoverScrimAlpha = compositionLocalOf { 0.34f }

data class ResolvedBackdrop(
    val uri: String,
    val bitmap: Bitmap,
)

private const val BackdropSamplePx = 48
private const val BackdropBlurRadiusPx = 4
private const val BackdropZoom = 1.6f
private const val WarpMeshCols = 10
private const val WarpMeshRows = 16
private const val WarpMeshVerts = (WarpMeshCols + 1) * (WarpMeshRows + 1)
private const val WarpStepsPerSecond = 30f
private const val WarpWakeMillis = 30L

private val blurredBackdropCache = LruCache<String, Bitmap>(24)

/**
 * Three-pass sliding-window box blur producing a Gaussian-like blur in O(w*h)
 * regardless of radius. Adapted from Mochy-Music's BackdropBlurTransformation.
 */
class BackdropBlurTransformation(private val radiusPx: Int) : Transformation() {
    override val cacheKey: String = "${this::class.qualifiedName}-$radiusPx"

    override suspend fun transform(input: Bitmap, size: CoilSize): Bitmap {
        if (radiusPx <= 0) return input
        val width = input.width
        val height = input.height
        if (width <= 1 || height <= 1) return input

        val pixels = IntArray(width * height)
        input.getPixels(pixels, 0, width, 0, 0, width, height)
        boxBlurPixels(pixels, width, height, radiusPx)

        val output = Bitmap.createBitmap(width, height, input.config ?: Bitmap.Config.ARGB_8888)
        output.setPixels(pixels, 0, width, 0, 0, width, height)
        return output
    }
}

private fun boxBlurPixels(pixels: IntArray, width: Int, height: Int, radius: Int) {
    if (radius <= 0 || width <= 1 || height <= 1) return
    val r = radius.coerceAtMost(max(width, height) - 1)
    val scratch = IntArray(max(width, height))
    repeat(3) {
        if (width > 1) boxBlurHorizontal(pixels, width, height, r.coerceAtMost(width - 1), scratch)
        if (height > 1) boxBlurVertical(pixels, width, height, r.coerceAtMost(height - 1), scratch)
    }
}

private fun boxBlurHorizontal(pixels: IntArray, width: Int, height: Int, radius: Int, row: IntArray) {
    if (radius <= 0) return
    val win = radius * 2 + 1
    val last = width - 1
    for (y in 0 until height) {
        val rowStart = y * width
        System.arraycopy(pixels, rowStart, row, 0, width)
        val first = row[0]
        var a = ((first ushr 24) and 0xFF) * (radius + 1)
        var r = ((first ushr 16) and 0xFF) * (radius + 1)
        var g = ((first ushr 8) and 0xFF) * (radius + 1)
        var b = (first and 0xFF) * (radius + 1)
        for (i in 1..radius) {
            val p = row[if (i <= last) i else last]
            a += (p ushr 24) and 0xFF
            r += (p ushr 16) and 0xFF
            g += (p ushr 8) and 0xFF
            b += p and 0xFF
        }
        for (x in 0 until width) {
            pixels[rowStart + x] =
                ((a / win) shl 24) or ((r / win) shl 16) or ((g / win) shl 8) or (b / win)
            val addIdx = x + radius + 1
            val subIdx = x - radius
            val add = row[if (addIdx <= last) addIdx else last]
            val sub = row[if (subIdx >= 0) subIdx else 0]
            a += ((add ushr 24) and 0xFF) - ((sub ushr 24) and 0xFF)
            r += ((add ushr 16) and 0xFF) - ((sub ushr 16) and 0xFF)
            g += ((add ushr 8) and 0xFF) - ((sub ushr 8) and 0xFF)
            b += (add and 0xFF) - (sub and 0xFF)
        }
    }
}

private fun boxBlurVertical(pixels: IntArray, width: Int, height: Int, radius: Int, col: IntArray) {
    if (radius <= 0) return
    val win = radius * 2 + 1
    val last = height - 1
    for (x in 0 until width) {
        for (y in 0 until height) col[y] = pixels[y * width + x]
        val first = col[0]
        var a = ((first ushr 24) and 0xFF) * (radius + 1)
        var r = ((first ushr 16) and 0xFF) * (radius + 1)
        var g = ((first ushr 8) and 0xFF) * (radius + 1)
        var b = (first and 0xFF) * (radius + 1)
        for (i in 1..radius) {
            val p = col[if (i <= last) i else last]
            a += (p ushr 24) and 0xFF
            r += (p ushr 16) and 0xFF
            g += (p ushr 8) and 0xFF
            b += p and 0xFF
        }
        for (y in 0 until height) {
            pixels[y * width + x] =
                ((a / win) shl 24) or ((r / win) shl 16) or ((g / win) shl 8) or (b / win)
            val addIdx = y + radius + 1
            val subIdx = y - radius
            val add = col[if (addIdx <= last) addIdx else last]
            val sub = col[if (subIdx >= 0) subIdx else 0]
            a += ((add ushr 24) and 0xFF) - ((sub ushr 24) and 0xFF)
            r += ((add ushr 16) and 0xFF) - ((sub ushr 16) and 0xFF)
            g += ((add ushr 8) and 0xFF) - ((sub ushr 8) and 0xFF)
            b += (add and 0xFF) - (sub and 0xFF)
        }
    }
}

/**
 * Walks [candidateUris] in order (current track first, then latest played covers)
 * and returns the first blurred cover bitmap that actually loads.
 */
suspend fun resolveBlurredBackdropBitmap(
    context: Context,
    candidateUris: List<String>,
): ResolvedBackdrop? = withContext(Dispatchers.IO) {
    val imageLoader = context.imageLoader
    val seen = HashSet<String>()
    for (uri in candidateUris) {
        if (uri.isBlank() || !seen.add(uri)) continue
        blurredBackdropCache.get(uri)?.let { cached ->
            if (!cached.isRecycled) {
                return@withContext ResolvedBackdrop(uri = uri, bitmap = cached)
            }
        }
        val bitmap = runCatching {
            val request = ImageRequest.Builder(context)
                .data(uri)
                .allowHardware(false)
                .transformations(BackdropBlurTransformation(BackdropBlurRadiusPx))
                .size(CoilSize(BackdropSamplePx, BackdropSamplePx))
                .build()
            imageLoader.execute(request).image?.toBitmap()
        }.getOrNull()

        if (bitmap != null && bitmap.width > 0 && bitmap.height > 0 && !bitmap.isRecycled) {
            val copy = if (bitmap.config == Bitmap.Config.HARDWARE) {
                bitmap.copy(Bitmap.Config.ARGB_8888, false)
            } else {
                bitmap
            }
            if (copy != null && !copy.isRecycled) {
                blurredBackdropCache.put(uri, copy)
                return@withContext ResolvedBackdrop(uri = uri, bitmap = copy)
            }
        }
    }
    null
}

/**
 * Mochy-Music-inspired blurred, gently warping album-cover backdrop.
 * Uses an AGSL RuntimeShader on Android 13+ (downscaled 4x at 30 Hz) and a small
 * 10x16 vertex drawBitmapMesh on older Android versions.
 */
@Composable
fun BlurredCoverBackdrop(
    bitmap: Bitmap?,
    isDarkTheme: Boolean,
    scrimAlpha: Float,
    fallbackColor: Color,
    modifier: Modifier = Modifier,
    animate: Boolean = true,
) {
    val time = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(animate, bitmap != null) {
        if (!animate || bitmap == null) return@LaunchedEffect
        while (isActive) {
            withInfiniteAnimationFrameNanos { nanos ->
                time.floatValue = ((nanos / 1_000_000f) * (100f / 100_000f)).mod(100f)
            }
            delay(WarpWakeMillis)
        }
    }
    val step by remember { derivedStateOf { floor(time.floatValue * WarpStepsPerSecond) } }

    Box(modifier = modifier.background(fallbackColor)) {
        Crossfade(
            targetState = bitmap,
            animationSpec = tween(durationMillis = 650, easing = FastOutSlowInEasing),
            label = "blurred-cover-backdrop-crossfade",
            modifier = Modifier.fillMaxSize()
        ) { target ->
            if (target != null && !target.isRecycled) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    AgslWarpedBackdrop(
                        bitmap = target,
                        step = { step },
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    MeshWarpedBackdrop(
                        bitmap = target,
                        step = { step },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }

        val overlayBrush = remember(isDarkTheme, scrimAlpha) {
            if (isDarkTheme) {
                val base = scrimAlpha.coerceIn(0.18f, 0.72f)
                Brush.verticalGradient(
                    0f to Color.Black.copy(alpha = (base * 0.85f).coerceAtMost(0.85f)),
                    0.5f to Color.Black.copy(alpha = base),
                    1f to Color.Black.copy(alpha = (base + 0.18f).coerceAtMost(0.82f)),
                )
            } else {
                val base = (scrimAlpha + 0.30f).coerceIn(0.45f, 0.80f)
                Brush.verticalGradient(
                    0f to Color.White.copy(alpha = (base * 0.90f).coerceAtMost(0.85f)),
                    0.5f to Color.White.copy(alpha = base),
                    1f to Color.White.copy(alpha = (base + 0.08f).coerceAtMost(0.86f)),
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(overlayBrush)
        )
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun AgslWarpedBackdrop(
    bitmap: Bitmap,
    step: () -> Float,
    modifier: Modifier = Modifier,
) {
    val shader = remember { RuntimeShader(DirectWarpShaderSource) }
    Spacer(
        modifier = modifier
            .downscaledLayer()
            .drawWithCache {
                val brush = ShaderBrush(shader)
                val input = BitmapShader(
                    bitmap,
                    Shader.TileMode.CLAMP,
                    Shader.TileMode.CLAMP,
                ).apply {
                    filterMode = BitmapShader.FILTER_MODE_LINEAR
                    setLocalMatrix(
                        Matrix().apply {
                            setScale(size.width / bitmap.width, size.height / bitmap.height)
                        }
                    )
                }
                onDrawBehind {
                    if (size.width <= 0f || size.height <= 0f || bitmap.isRecycled) return@onDrawBehind
                    shader.setInputShader("image", input)
                    shader.setFloatUniform("resolution", size.width, size.height)
                    shader.setFloatUniform("time", step() / WarpStepsPerSecond)
                    shader.setFloatUniform("zoom", BackdropZoom)
                    drawRect(brush = brush)
                }
            }
    )
}

@Composable
private fun MeshWarpedBackdrop(
    bitmap: Bitmap,
    step: () -> Float,
    modifier: Modifier = Modifier,
) {
    Spacer(
        modifier = modifier.drawWithCache {
            val verts = FloatArray(WarpMeshVerts * 2)
            val paint = Paint(Paint.FILTER_BITMAP_FLAG)
            onDrawBehind {
                if (size.width <= 0f || size.height <= 0f || bitmap.isRecycled) return@onDrawBehind
                val t = (step() / WarpStepsPerSecond) * 0.5f
                val w = size.width
                val h = size.height
                val cx = w * 0.5f
                val cy = h * 0.5f
                var idx = 0
                for (row in 0..WarpMeshRows) {
                    val v = row.toFloat() / WarpMeshRows
                    for (col in 0..WarpMeshCols) {
                        val u = col.toFloat() / WarpMeshCols
                        val wx = (sin(v * 3.0f + t) * 0.05f + cos(u * 2.0f - t * 0.6f) * 0.04f)
                        val wy = (cos(u * 3.0f + t * 0.7f) * 0.05f + sin(v * 2.5f + t * 0.9f) * 0.04f)
                        verts[idx++] = cx + ((u - wx) - 0.5f) * w * BackdropZoom
                        verts[idx++] = cy + ((v - wy) - 0.5f) * h * BackdropZoom
                    }
                }
                drawIntoCanvas { canvas ->
                    canvas.nativeCanvas.drawBitmapMesh(
                        bitmap,
                        WarpMeshCols,
                        WarpMeshRows,
                        verts,
                        0,
                        null,
                        0,
                        paint,
                    )
                }
            }
        }
    )
}

private const val Downscale = 4

private fun Modifier.downscaledLayer(): Modifier = layout { measurable, constraints ->
    val width = if (constraints.hasBoundedWidth) constraints.maxWidth else constraints.minWidth
    val height = if (constraints.hasBoundedHeight) constraints.maxHeight else constraints.minHeight
    val small = measurable.measure(
        Constraints.fixed(
            ((width + Downscale - 1) / Downscale).coerceAtLeast(1),
            ((height + Downscale - 1) / Downscale).coerceAtLeast(1),
        )
    )
    layout(width, height) {
        small.placeWithLayer(0, 0) {
            scaleX = Downscale.toFloat()
            scaleY = Downscale.toFloat()
            transformOrigin = TransformOrigin(0f, 0f)
            compositingStrategy = CompositingStrategy.Offscreen
        }
    }
}

private const val DirectWarpShaderSource = """
uniform float2 resolution;
uniform float time;
uniform float zoom;
uniform shader image;

half4 main(float2 fragCoord) {
    float2 centre = resolution * 0.5;
    float2 p = centre + (fragCoord - centre) / zoom;
    float2 uv = p / resolution;
    float t = time * 0.5;

    float2 warpOffset = float2(
        sin(uv.y * 3.0 + t) * 0.05 + cos(uv.x * 2.0 - t * 0.6) * 0.04,
        cos(uv.x * 3.0 + t * 0.7) * 0.05 + sin(uv.y * 2.5 + t * 0.9) * 0.04
    );

    return image.eval(p + warpOffset * resolution);
}
"""
