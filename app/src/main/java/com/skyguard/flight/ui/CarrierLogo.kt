package com.skyguard.flight.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Size
import coil.transform.Transformation
import com.skyguard.flight.R
import com.skyguard.flight.AviationRegistry

internal data class TrimRect(val x: Int, val y: Int, val width: Int, val height: Int)

internal fun computeTransparentTrimBounds(
    width: Int,
    height: Int,
    pad: Int = 2,
    alphaAt: (Int, Int) -> Int,
): TrimRect? {
    if (width <= 0 || height <= 0) return null
    var minX = width
    var minY = height
    var maxX = -1
    var maxY = -1
    for (y in 0 until height) {
        for (x in 0 until width) {
            if (alphaAt(x, y) > 16) {
                if (x < minX) minX = x
                if (x > maxX) maxX = x
                if (y < minY) minY = y
                if (y > maxY) maxY = y
            }
        }
    }
    if (maxX <= minX || maxY <= minY) return null
    val sx = (minX - pad).coerceAtLeast(0)
    val sy = (minY - pad).coerceAtLeast(0)
    val sw = (maxX - minX + 1 + pad * 2).coerceAtMost(width - sx)
    val sh = (maxY - minY + 1 + pad * 2).coerceAtMost(height - sy)
    // Only crop when transparent margins waste a noticeable share of the canvas (e.g. wide 200x200 wordmarks JU/AF/OS).
    if (sw >= (width * 0.92f).toInt() && sh >= (height * 0.92f).toInt()) return null
    return TrimRect(sx, sy, sw, sh)
}

private object TrimTransparentTransformation : Transformation {
    override val cacheKey: String = "skyobs_trim_transparent_v1"

    override suspend fun transform(input: Bitmap, size: Size): Bitmap {
        val readable = if (input.config == Bitmap.Config.HARDWARE) {
            input.copy(Bitmap.Config.ARGB_8888, false)
        } else input
        val shouldRecycleReadable = readable !== input
        return try {
            val w = readable.width
            val h = readable.height
            val pixels = IntArray(w * h)
            readable.getPixels(pixels, 0, w, 0, 0, w, h)
            val bounds = computeTransparentTrimBounds(w, h) { x, y ->
                (pixels[y * w + x] ushr 24) and 0xFF
            } ?: return input
            Bitmap.createBitmap(readable, bounds.x, bounds.y, bounds.width, bounds.height)
        } catch (_: Throwable) {
            input
        } finally {
            if (shouldRecycleReadable) readable.recycle()
        }
    }
}

internal data class CarrierMarkAnalysis(
    val tintable: Boolean,
    val hasOpaqueCorners: Boolean,
    val dominantRgb: Int? = null,
)

internal fun analyzeCarrierMarkArgb(
    width: Int,
    height: Int,
    argbAt: (Int, Int) -> Int,
): CarrierMarkAnalysis {
    if (width <= 0 || height <= 0) return CarrierMarkAnalysis(false, false, null)
    val corners = intArrayOf(
        (argbAt(0, 0) ushr 24) and 0xFF,
        (argbAt(width - 1, 0) ushr 24) and 0xFF,
        (argbAt(0, height - 1) ushr 24) and 0xFF,
        (argbAt(width - 1, height - 1) ushr 24) and 0xFF,
    )
    val hasOpaqueCorners = corners.count { it > 100 } >= 2
    val stepX = (width / 16).coerceAtLeast(1)
    val stepY = (height / 16).coerceAtLeast(1)
    var total = 0
    var opaque = 0
    var whiteInterior = 0
    var coloredOrDark = 0
    var sumR = 0L
    var sumG = 0L
    var sumB = 0L
    var coloredSamples = 0
    var y = 0
    while (y < height) {
        var x = 0
        while (x < width) {
            total++
            val argb = argbAt(x, y)
            val a = (argb ushr 24) and 0xFF
            if (a > 200) {
                opaque++
                val r = (argb ushr 16) and 0xFF
                val g = (argb ushr 8) and 0xFF
                val b = argb and 0xFF
                val mx = maxOf(r, g, b)
                val mn = minOf(r, g, b)
                if (mn >= 210) whiteInterior++
                if ((mx - mn) >= 50 || mx <= 130) {
                    coloredOrDark++
                    sumR += r
                    sumG += g
                    sumB += b
                    coloredSamples++
                }
            }
            x += stepX
        }
        y += stepY
    }
    val domRgb = if (coloredSamples > 0) {
        ((sumR / coloredSamples).toInt() shl 16) or
            ((sumG / coloredSamples).toInt() shl 8) or
            (sumB / coloredSamples).toInt()
    } else null
    if (hasOpaqueCorners || total == 0 || opaque == 0) {
        return CarrierMarkAnalysis(false, hasOpaqueCorners, domRgb)
    }
    val opaqueRatio = opaque.toFloat() / total
    if (opaqueRatio > 0.85f) {
        return CarrierMarkAnalysis(false, false, domRgb)
    }
    // Multicolor filled tails / badges with white interior graphics (e.g. QF kangaroo on red tail, VS Virgin script)
    // must never be flattened to a monochrome silhouette.
    val whiteRatio = whiteInterior.toFloat() / opaque
    val coloredRatio = coloredOrDark.toFloat() / opaque
    val hasWhiteInteriorGraphic = whiteRatio >= 0.06f && coloredRatio >= 0.25f
    return CarrierMarkAnalysis(!hasWhiteInteriorGraphic, false, domRgb)
}

internal fun shouldTintCarrierMarkArgb(width: Int, height: Int, argbAt: (Int, Int) -> Int): Boolean =
    analyzeCarrierMarkArgb(width, height, argbAt).tintable

internal fun carrierMarkNeedsLightBadge(analysis: CarrierMarkAnalysis, headerPrimaryArgb: Int?): Boolean {
    if (analysis.tintable) return false
    if (analysis.hasOpaqueCorners) return false
    val dom = analysis.dominantRgb ?: return false
    val bg = headerPrimaryArgb ?: return false
    val dr = ((dom ushr 16) and 0xFF) - ((bg ushr 16) and 0xFF)
    val dg = ((dom ushr 8) and 0xFF) - ((bg ushr 8) and 0xFF)
    val db = (dom and 0xFF) - (bg and 0xFF)
    return dr * dr + dg * dg + db * db < 130 * 130
}

internal fun shouldTintCarrierMark(width: Int, height: Int, alphaAt: (Int, Int) -> Int): Boolean {
    if (width <= 0 || height <= 0) return false
    val corners = intArrayOf(
        alphaAt(0, 0),
        alphaAt(width - 1, 0),
        alphaAt(0, height - 1),
        alphaAt(width - 1, height - 1),
    )
    if (corners.count { it > 100 } >= 2) return false
    val stepX = (width / 10).coerceAtLeast(1)
    val stepY = (height / 10).coerceAtLeast(1)
    var total = 0
    var opaque = 0
    var y = 0
    while (y < height) {
        var x = 0
        while (x < width) {
            total++
            if (alphaAt(x, y) > 200) opaque++
            x += stepX
        }
        y += stepY
    }
    return total > 0 && opaque.toFloat() / total <= 0.85f
}

private val markAnalysisCache = ConcurrentHashMap<String, CarrierMarkAnalysis>()

private fun analyzeDrawableMark(drawable: Drawable): CarrierMarkAnalysis {
    val bmp = (drawable as? BitmapDrawable)?.bitmap ?: return CarrierMarkAnalysis(false, false, null)
    val readable = if (bmp.config == Bitmap.Config.HARDWARE) {
        bmp.copy(Bitmap.Config.ARGB_8888, false)
    } else bmp
    val shouldRecycle = readable !== bmp
    return try {
        analyzeCarrierMarkArgb(readable.width, readable.height) { x, y ->
            readable.getPixel(x, y)
        }
    } finally {
        if (shouldRecycle) readable.recycle()
    }
}

private fun analyzeLocalAsset(context: android.content.Context, iata: String): CarrierMarkAnalysis? =
    runCatching {
        context.assets.open("airline_marks/$iata.png").use { stream ->
            val bmp = BitmapFactory.decodeStream(stream) ?: return null
            try {
                analyzeCarrierMarkArgb(bmp.width, bmp.height) { x, y ->
                    bmp.getPixel(x, y)
                }
            } finally {
                bmp.recycle()
            }
        }
    }.getOrNull()

@Composable
internal fun CarrierLogo(
    code: String?,
    vector: Int?,
    tint: Color,
    onBrand: Color? = null,
    transparentLightStrip: Boolean = false,
    forceKnockout: Boolean? = null,
    brandBg: Color? = null,
    isWatermark: Boolean = false,
) {
    if (!com.skyguard.flight.moduleOn(com.skyguard.flight.AppModule.LOGOS)) return
    if (!com.skyguard.flight.PlayConfig.allowed(LocalContext.current, "logos")) return
    if (vector != null) {
        Icon(painterResource(vector), contentDescription = null, modifier = Modifier.size(28.dp), tint = tint)
        return
    }
    val id = code?.trim()?.uppercase() ?: return
    val iata = if (id.length == 3) AviationRegistry.findAirline(id)?.iata ?: return else id
    if (!iata.matches(Regex("[A-Z0-9]{2}")) || iata == "4O" || iata == "MW") return
    key(iata) {
        val context = LocalContext.current
        var prompt by remember { mutableStateOf(false) }
        var local by remember { mutableStateOf(true) }
        var missing by remember { mutableStateOf(false) }
        var fetch by remember { mutableStateOf(false) }
        val cacheKey = "$iata|$local"
        var analysis by remember(cacheKey) { mutableStateOf(markAnalysisCache[cacheKey]) }
        LaunchedEffect(cacheKey, onBrand != null) {
            if (onBrand != null && local && analysis == null) {
                val detected = withContext(Dispatchers.IO) { analyzeLocalAsset(context, iata) }
                if (detected != null) {
                    markAnalysisCache[cacheKey] = detected
                    analysis = detected
                }
            }
        }
        val detected = analysis
        // Watermarks skip opaque-corner tiles (would paint a solid block); normal header logos never flatten multicolor/white-interior tails.
        if (isWatermark && detected?.hasOpaqueCorners == true) return
        val useKnockout = when {
            onBrand == null -> false
            isWatermark -> detected?.hasOpaqueCorners != true
            iata == "FJ" && detected?.hasOpaqueCorners == false -> true
        forceKnockout == false -> false
            forceKnockout == true -> detected?.tintable != false
            else -> detected?.tintable == true
        }
        val headerPrimaryArgb = brandBg?.let {
            ((it.red * 255f).toInt() shl 16) or ((it.green * 255f).toInt() shl 8) or (it.blue * 255f).toInt()
        }
        val needsBadge = !isWatermark && onBrand != null && !useKnockout &&
            detected != null && carrierMarkNeedsLightBadge(detected, headerPrimaryArgb)
        val tile = when {
            onBrand != null && iata in setOf("AS", "UA", "FJ") -> Modifier.size(28.dp)
        needsBadge -> Modifier
                .height(28.dp)
                .widthIn(max = 96.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(Color.White.copy(alpha = 0.94f))
                .padding(horizontal = 4.dp, vertical = 2.dp)
            transparentLightStrip || onBrand != null -> Modifier.height(28.dp).widthIn(max = 96.dp)
            else -> Modifier.size(32.dp).background(Color.White, RoundedCornerShape(6.dp)).padding(2.dp)
        }
        if (missing) {
            // Недостающий логотип личная версия предлагает скачать, публичная просто не показывает.
            if (!com.skyguard.flight.Edition.play) IconButton(onClick = { prompt = true }) {
                Icon(Icons.Default.Download, stringResource(R.string.sg_get_logo, iata))
            }
        } else {
            val request = remember(fetch, local, onBrand != null) {
                ImageRequest.Builder(context)
                    .data(if (local) "file:///android_asset/airline_marks/$iata.png" else "https://cdn.jsdelivr.net/gh/spydogenesis/airlines-logo@latest/airlines-logo/200x200/$iata.png")
                    .networkCachePolicy(if (fetch) CachePolicy.ENABLED else CachePolicy.DISABLED)
                    .allowHardware(false)
                    .transformations(TrimTransparentTransformation)
                    .size(200).build()
            }
            AsyncImage(
                model = request,
                contentDescription = null,
                modifier = tile,
                contentScale = ContentScale.Fit,
                alignment = androidx.compose.ui.Alignment.Center,
                colorFilter = when {
                    useKnockout && iata == "FJ" && !isWatermark && headerPrimaryArgb == 0x382B1F -> ColorFilter.tint(Color.White)
                    useKnockout -> ColorFilter.tint(onBrand!!)
                    else -> null
                },
                onSuccess = { state ->
                    if (onBrand != null) {
                        val updated = analyzeDrawableMark(state.result.drawable)
                        markAnalysisCache[cacheKey] = updated
                        analysis = updated
                    }
                },
                onError = {
                    if (fetch) android.widget.Toast.makeText(context, R.string.sg_logo_error, android.widget.Toast.LENGTH_SHORT).show()
                    analysis = null
                    if (local) local = false else missing = true
                },
            )
        }
        if (prompt) AlertDialog(
            onDismissRequest = { prompt = false },
            title = { Text(stringResource(R.string.sg_get_logo, iata)) },
            text = { Text(stringResource(R.string.sg_logo_info, iata)) },
            confirmButton = {
                TextButton(onClick = { prompt = false; missing = false; fetch = true }, shape = MaterialTheme.shapes.small) {
                    Text(stringResource(R.string.sg_download))
                }
            },
            dismissButton = {
                TextButton(onClick = { prompt = false }, shape = MaterialTheme.shapes.small) { Text(stringResource(android.R.string.cancel)) }
            },
        )
    }
}
