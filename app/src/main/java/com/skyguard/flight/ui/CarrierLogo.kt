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
import com.skyguard.flight.R
import com.skyguard.flight.AviationRegistry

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

private val tintableMarkCache = ConcurrentHashMap<String, Boolean>()

private fun isTintableMark(drawable: Drawable): Boolean {
    val bmp = (drawable as? BitmapDrawable)?.bitmap ?: return false
    val readable = if (bmp.config == Bitmap.Config.HARDWARE) {
        bmp.copy(Bitmap.Config.ARGB_8888, false)
    } else bmp
    val shouldRecycle = readable !== bmp
    return try {
        shouldTintCarrierMark(readable.width, readable.height) { x, y ->
            android.graphics.Color.alpha(readable.getPixel(x, y))
        }
    } finally {
        if (shouldRecycle) readable.recycle()
    }
}

private fun isTintableLocalAsset(context: android.content.Context, iata: String): Boolean? =
    runCatching {
        context.assets.open("airline_marks/$iata.png").use { stream ->
            val bmp = BitmapFactory.decodeStream(stream) ?: return null
            try {
                shouldTintCarrierMark(bmp.width, bmp.height) { x, y ->
                    android.graphics.Color.alpha(bmp.getPixel(x, y))
                }
            } finally {
                bmp.recycle()
            }
        }
    }.getOrNull()

@Composable
internal fun CarrierLogo(code: String?, vector: Int?, tint: Color, onBrand: Color? = null, transparentLightStrip: Boolean = false) {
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
        var tintable by remember(cacheKey) { mutableStateOf(tintableMarkCache[cacheKey]) }
        LaunchedEffect(cacheKey, onBrand != null) {
            if (onBrand != null && local && tintable == null) {
                val detected = withContext(Dispatchers.IO) { isTintableLocalAsset(context, iata) }
                if (detected != null) {
                    tintableMarkCache[cacheKey] = detected
                    tintable = detected
                }
            }
        }
        val tile = when {
            transparentLightStrip -> Modifier.height(28.dp).widthIn(max = 56.dp)
            onBrand == null -> Modifier.size(32.dp).background(Color.White, RoundedCornerShape(6.dp)).padding(2.dp)
            tintable == false -> Modifier.size(28.dp).clip(RoundedCornerShape(6.dp))
                .border(0.75.dp, onBrand.copy(alpha = 0.25f), RoundedCornerShape(6.dp))
            else -> Modifier.height(28.dp).widthIn(max = 52.dp)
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
                    .allowHardware(onBrand == null)
                    .size(128).build()
            }
            AsyncImage(
                model = request,
                contentDescription = null,
                modifier = tile,
                contentScale = ContentScale.Fit,
                colorFilter = if (onBrand != null && tintable == true) ColorFilter.tint(onBrand) else null,
                onSuccess = { state ->
                    if (onBrand != null) {
                        val detected = isTintableMark(state.result.drawable)
                        tintableMarkCache[cacheKey] = detected
                        tintable = detected
                    }
                },
                onError = {
                    if (fetch) android.widget.Toast.makeText(context, R.string.sg_logo_error, android.widget.Toast.LENGTH_SHORT).show()
                    tintable = null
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
