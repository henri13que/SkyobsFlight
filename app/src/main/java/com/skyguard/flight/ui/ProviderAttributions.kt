package com.skyguard.flight.ui

import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.skyguard.flight.R
import com.skyguard.flight.YandexCopyright
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

@Composable
internal fun OpenMeteoAttribution(modifier: Modifier = Modifier) {
    val uriHandler = LocalUriHandler.current
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        TextButton(
            onClick = { runCatching { uriHandler.openUri("https://open-meteo.com/") } },
            colors = ButtonDefaults.textButtonColors(
                containerColor = Color.Transparent,
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
            ),
            contentPadding = PaddingValues(horizontal = 2.dp, vertical = 0.dp),
        ) {
            Text(stringResource(R.string.open_meteo_attribution), style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp))
        }
        TextButton(
            onClick = { runCatching { uriHandler.openUri("https://creativecommons.org/licenses/by/4.0/") } },
            colors = ButtonDefaults.textButtonColors(
                containerColor = Color.Transparent,
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
            ),
            contentPadding = PaddingValues(horizontal = 2.dp, vertical = 0.dp),
        ) {
            Text("CC BY 4.0", style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp))
        }
    }
}

@Composable
internal fun YandexAttribution(data: YandexCopyright?, modifier: Modifier = Modifier) {
    val resources = LocalContext.current.resources
    val logo = remember(resources) {
        val encoded = resources.openRawResource(R.raw.yandex_schedules_logo).bufferedReader().use { it.readText() }
        val bytes = Base64.decode(encoded, Base64.DEFAULT)
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
    }
    val uriHandler = LocalUriHandler.current
    val attribution = data?.text?.takeIf(String::isNotBlank) ?: stringResource(R.string.yandex_attribution_text)
    val destination = yandexDestination(data?.url) ?: "https://rasp.yandex.ru/"
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (logo != null) {
            Image(
                bitmap = logo,
                contentDescription = null,
                modifier = Modifier
                    .background(Color.White, RoundedCornerShape(4.dp))
                    .padding(horizontal = 6.dp, vertical = 4.dp)
                    .width(49.dp)
                    .height(20.dp),
            )
        }
        TextButton(
            onClick = { runCatching { uriHandler.openUri(destination) } },
            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
        ) {
            Text(attribution, style = MaterialTheme.typography.labelSmall)
        }
    }
}

private fun yandexDestination(raw: String?): String? {
    val value = raw?.trim()?.let { if (it.startsWith("//")) "https:$it" else it } ?: return null
    val url = value.toHttpUrlOrNull() ?: return null
    val host = url.host.lowercase()
    if (host != "rasp.yandex.ru" && host != "yandex.ru" && !host.endsWith(".yandex.ru")) return null
    return url.newBuilder().scheme("https").build().toString()
}
