package com.skyguard.flight.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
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

@Composable
internal fun CarrierLogo(code: String?, vector: Int?, tint: Color, onBrand: Color? = null) {
    if (vector != null) {
        Icon(painterResource(vector), contentDescription = null, modifier = Modifier.size(28.dp), tint = tint)
        return
    }
    val id = code?.trim()?.uppercase() ?: return
    val iata = if (id.length == 3) AviationRegistry.findAirline(id)?.iata ?: return else id
    if (!iata.matches(Regex("[A-Z0-9]{2}")) || iata == "4O" || iata == "MW") return
    val tile = if (onBrand != null) {
        Modifier.height(28.dp).widthIn(max = 52.dp)
    } else {
        Modifier.size(32.dp).background(Color.White, RoundedCornerShape(6.dp)).padding(2.dp)
    }
    key(iata) {
        val context = LocalContext.current
        var prompt by remember { mutableStateOf(false) }
        var local by remember { mutableStateOf(true) }
        var missing by remember { mutableStateOf(false) }
        var fetch by remember { mutableStateOf(false) }
        if (missing) {
            IconButton(onClick = { prompt = true }) {
                Icon(Icons.Default.Download, stringResource(R.string.sg_get_logo, iata))
            }
        } else {
            val request = remember(fetch, local) {
                ImageRequest.Builder(context)
                    .data(if (local) "file:///android_asset/airline_marks/$iata.png" else "https://cdn.jsdelivr.net/gh/spydogenesis/airlines-logo@latest/airlines-logo/200x200/$iata.png")
                    .networkCachePolicy(if (fetch) CachePolicy.ENABLED else CachePolicy.DISABLED)
                    .size(128).build()
            }
            AsyncImage(
                model = request,
                contentDescription = null,
                modifier = tile,
                contentScale = ContentScale.Fit,
                colorFilter = onBrand?.let { ColorFilter.tint(it) },
                onError = {
                    if (fetch) android.widget.Toast.makeText(context, R.string.sg_logo_error, android.widget.Toast.LENGTH_SHORT).show()
                    if (local) local = false else missing = true
                },
            )
        }
        if (prompt) AlertDialog(
            onDismissRequest = { prompt = false },
            title = { Text(stringResource(R.string.sg_get_logo, iata)) },
            text = { Text(stringResource(R.string.sg_logo_info, iata)) },
            confirmButton = {
                TextButton(onClick = { prompt = false; missing = false; fetch = true }) {
                    Text(stringResource(R.string.sg_download))
                }
            },
            dismissButton = {
                TextButton(onClick = { prompt = false }) { Text(stringResource(android.R.string.cancel)) }
            },
        )
    }
}
