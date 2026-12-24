package com.skyguard.flight.ui

import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.skyguard.flight.R
import com.skyguard.flight.YandexCopyright
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

@Composable
internal fun OpenMeteoAttribution(modifier: Modifier = Modifier) {
    val uriHandler = LocalUriHandler.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.58f)
    Row(
        modifier = modifier.padding(top = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(R.string.open_meteo_attribution),
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 12.sp,
                textDecoration = TextDecoration.Underline,
            ),
            color = muted,
            modifier = Modifier.clickable { runCatching { uriHandler.openUri("https://open-meteo.com/") } },
        )
        Text("·", fontSize = 12.sp, color = muted)
        Text(
            "CC BY 4.0",
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 12.sp,
                textDecoration = TextDecoration.Underline,
            ),
            color = muted,
            modifier = Modifier.clickable { runCatching { uriHandler.openUri("https://creativecommons.org/licenses/by/4.0/") } },
        )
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
    val attribution = yandexSentText(data) ?: stringResource(R.string.yandex_attribution_text)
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
        Text(
            attribution,
            Modifier.clickable(role = Role.Button) { runCatching { uriHandler.openUri(destination) } }.padding(horizontal = 6.dp, vertical = 14.dp),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

/** Яндекс присылает подпись только по-русски, в английском интерфейсе её заменяет перевод. */
internal fun yandexSentText(data: YandexCopyright?): String? =
    data?.text?.takeIf { it.isNotBlank() && !com.skyguard.flight.englishUi() }

private fun yandexDestination(raw: String?): String? {
    val value = raw?.trim()?.let { if (it.startsWith("//")) "https:$it" else it } ?: return null
    val url = value.toHttpUrlOrNull() ?: return null
    val host = url.host.lowercase()
    if (host != "rasp.yandex.ru" && host != "yandex.ru" && !host.endsWith(".yandex.ru")) return null
    return url.newBuilder().scheme("https").build().toString()
}
