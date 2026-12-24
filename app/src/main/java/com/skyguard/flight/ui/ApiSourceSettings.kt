package com.skyguard.flight.ui

import com.skyguard.flight.tr
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.skyguard.flight.BuildConfig
import com.skyguard.flight.OPEN_SKY_LAN_URL
import com.skyguard.flight.ApiKeys
import com.skyguard.flight.skyChannel
import com.skyguard.flight.SkyChannel
import com.skyguard.flight.ProxyConfig
import com.skyguard.flight.requiresLocalNetworkPermission
import com.skyguard.flight.R
import kotlinx.coroutines.launch

@Composable
internal fun ApiSourceSettings(
    saved: ApiKeys,
    draft: ApiKeys,
    onChange: (ApiKeys) -> Unit,
    onCheckOpenSky: suspend (ApiKeys) -> Int,
    onCheckVariFlight: suspend (ApiKeys) -> Int,
) {
    var showSources by rememberSaveable { mutableStateOf(false) }
    var showGuide by rememberSaveable {
        mutableStateOf(saved.yandex.isBlank() && saved.rapidApi.isBlank() && saved.oagKey.isBlank())
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = { showSources = !showSources }, shape = MaterialTheme.shapes.small) {
            Text(stringResource(if (showSources) R.string.api_sources_collapse else R.string.api_sources_expand))
        }
        if (showSources) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.api_sources_title), fontWeight = FontWeight.SemiBold)
                Text(stringResource(R.string.api_sources_intro), style = MaterialTheme.typography.bodySmall)
                var advanced by rememberSaveable { mutableStateOf(false) }
                Text(stringResource(R.string.api_quick_start), style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = { showGuide = !showGuide }, shape = MaterialTheme.shapes.small) {
                    Text(stringResource(if (showGuide) R.string.api_guide_hide else R.string.api_guide_show))
                }
                ApiSourceField(
                    R.string.api_yandex_name, saved.yandex, draft.yandex, { onChange(draft.copy(yandex = it)) },
                    showGuide, R.string.api_yandex_steps, "https://yandex.ru/dev/rasp/doc/ru/concepts/access",
                )
                ApiSourceField(
                    R.string.api_aerodatabox_name, saved.rapidApi, draft.rapidApi, { onChange(draft.copy(rapidApi = it)) },
                    showGuide, R.string.api_aerodatabox_steps, "https://aerodatabox.com/api-spec",
                )
                ApiSourceField(
                    R.string.api_oag_name, saved.oagKey, draft.oagKey, { onChange(draft.copy(oagKey = it)) },
                    showGuide, R.string.api_oag_description, "https://developers.oag.com/",
                )
                TextButton(onClick = { advanced = !advanced }, shape = MaterialTheme.shapes.small) {
                    Text(stringResource(if (advanced) R.string.api_sources_collapse else R.string.api_extra_products))
                }
                if (advanced) {
                    ApiSourceField(
                        R.string.api_oag_connections_name, saved.oagConnectionsKey, draft.oagConnectionsKey, { onChange(draft.copy(oagConnectionsKey = it)) },
                        showGuide, R.string.api_oag_connections_steps, "https://developers.oag.com/",
                    )
                    ApiSourceField(
                        R.string.api_oag_master_name, saved.oagMasterDataKey, draft.oagMasterDataKey, { onChange(draft.copy(oagMasterDataKey = it)) },
                        showGuide, R.string.api_oag_master_steps, "https://developers.oag.com/",
                    )
                }
                Text(stringResource(R.string.api_local_section_title), fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 12.dp))
                Text(stringResource(R.string.api_local_section_subtitle), style = MaterialTheme.typography.bodySmall)
                OpenSkySourceSettings(saved, draft, onChange, onCheckOpenSky, showGuide)
                VariFlightSourceSettings(saved, draft, onChange, onCheckVariFlight, showGuide)
                Text(stringResource(R.string.api_registry_data_credit), style = MaterialTheme.typography.bodySmall)
                val registryUriHandler = LocalUriHandler.current
                TextButton(onClick = {
                    runCatching { registryUriHandler.openUri("https://github.com/opentraveldata/opentraveldata") }
                }, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.api_registry_optd)) }
                TextButton(onClick = {
                    runCatching { registryUriHandler.openUri("https://creativecommons.org/licenses/by/4.0/") }
                }, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.api_registry_license)) }
                TextButton(onClick = {
                    runCatching { registryUriHandler.openUri("https://ourairports.com/data/") }
                }, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.api_registry_ourairports)) }
                Text(stringResource(R.string.api_open_meteo_conditions), style = MaterialTheme.typography.bodySmall)
                val termsUriHandler = LocalUriHandler.current
                TextButton(onClick = { runCatching { termsUriHandler.openUri("https://open-meteo.com/en/terms") } }, shape = MaterialTheme.shapes.small) {
                    Text(stringResource(R.string.api_open_meteo_terms))
                }
                if (showGuide) {
                    Text(stringResource(R.string.api_verify_steps), style = MaterialTheme.typography.bodySmall)
                    Text(stringResource(R.string.api_limits_notice), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun OpenSkySourceSettings(
    saved: ApiKeys,
    draft: ApiKeys,
    onChange: (ApiKeys) -> Unit,
    onCheck: suspend (ApiKeys) -> Int,
    showGuide: Boolean,
) {
    val scope = rememberCoroutineScope()
    val handler = LocalUriHandler.current
    val url = draft.openSkyProxyUrl
    val token = draft.openSkyProxyToken
    val docker = draft.openSkyUseProxy
    val personal = draft.skyChannel == SkyChannel.PERSONAL
    val valid = draft.skyChannel != SkyChannel.INVALID
    var result by remember(docker, url, token, draft.openSkyClientId, draft.openSkyClientSecret, draft.openSkyLicenseConfirmed) { mutableStateOf<Int?>(null) }
    var checking by remember(url, token) { mutableStateOf(false) }
    var linkFailed by remember { mutableStateOf(false) }
    val context = LocalContext.current
    fun check() {
        checking = true
        scope.launch {
            try {
                result = onCheck(draft)
            } finally {
                checking = false
            }
        }
    }
    val lanPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) check() else result = R.string.api_opensky_lan_permission
    }
    val setupStatus = when {
        !draft.openSkyLicenseConfirmed -> R.string.api_opensky_license_required
        !valid -> R.string.os_invalid322
        docker != saved.openSkyUseProxy -> R.string.api_key_unsaved
        !docker && (draft.openSkyClientId != saved.openSkyClientId || draft.openSkyClientSecret != saved.openSkyClientSecret) ->
            R.string.api_key_unsaved
        personal -> R.string.api_opensky_personal_configured
        !docker -> R.string.os_public322
        url.trim() != saved.openSkyProxyUrl || token.trim() != saved.openSkyProxyToken -> R.string.api_key_unsaved
        else -> R.string.api_opensky_configured
    }

    Column {
        Text(stringResource(R.string.api_opensky_name), fontWeight = FontWeight.Medium)
        Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text(stringResource(R.string.os_docker322), Modifier.weight(1f))
            androidx.compose.material3.Switch(
                checked = docker, enabled = !checking,
                onCheckedChange = { onChange(draft.copy(openSkyUseProxy = it)) },
            )
        }
        Text(stringResource(if (docker) R.string.os_proxy_hint322 else R.string.os_direct_hint322),
            style = MaterialTheme.typography.bodySmall)
        if (!docker) {
        OutlinedTextField(
            value = draft.openSkyClientId,
            onValueChange = { onChange(draft.copy(openSkyClientId = it)) },
            label = { Text("OpenSky Client ID") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = draft.openSkyClientSecret,
            onValueChange = { onChange(draft.copy(openSkyClientSecret = it)) },
            label = { Text("OpenSky Client Secret") },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        } else {
        OutlinedTextField(
            value = url,
            onValueChange = { onChange(draft.copy(openSkyProxyUrl = it)) },
            label = { Text(stringResource(R.string.api_opensky_url)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = token,
            onValueChange = { onChange(draft.copy(openSkyProxyToken = it)) },
            label = { Text(stringResource(R.string.api_opensky_token)) },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        }
        Row(
            modifier = Modifier.fillMaxWidth().clickable {
                onChange(draft.copy(openSkyLicenseConfirmed = !draft.openSkyLicenseConfirmed))
            },
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        ) {
            Checkbox(
                checked = draft.openSkyLicenseConfirmed,
                onCheckedChange = { onChange(draft.copy(openSkyLicenseConfirmed = it)) },
            )
            Text(stringResource(R.string.api_opensky_license_confirm), style = MaterialTheme.typography.bodySmall)
        }
        if (docker && BuildConfig.OPEN_SKY_LAN_TOKEN.isNotEmpty() &&
            (url != OPEN_SKY_LAN_URL || token != BuildConfig.OPEN_SKY_LAN_TOKEN)) {
            TextButton(onClick = { onChange(draft.copy(openSkyProxyUrl = OPEN_SKY_LAN_URL, openSkyProxyToken = BuildConfig.OPEN_SKY_LAN_TOKEN)) }, shape = MaterialTheme.shapes.small) {
                Text(stringResource(R.string.api_opensky_lan_preset))
            }
        }
        if (result == R.string.api_opensky_lan_permission) {
            TextButton(onClick = {
                context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
            }, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.api_opensky_lan_settings)) }
        }
        Text(
            tr("Прямое подключение к OpenSky Network (без Docker). Укажите Client ID и Secret для личного API, либо оставьте поля пустыми для публичных бесплатных запросов.", "Direct connection to the OpenSky Network (without Docker). Enter a Client ID and Secret for your own API access, or leave the fields empty for free public requests."),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(stringResource(result ?: setupStatus), style = MaterialTheme.typography.bodySmall)
        TextButton(
            onClick = {
                val host = ProxyConfig.from(url, token)?.baseUrl?.host.orEmpty()
                if (docker && Build.VERSION.SDK_INT >= 37 && requiresLocalNetworkPermission(host) &&
                    context.checkSelfPermission(Manifest.permission.ACCESS_LOCAL_NETWORK) != PackageManager.PERMISSION_GRANTED) {
                    lanPermission.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
                } else check()
            },
            enabled = valid && draft.openSkyLicenseConfirmed && !checking,
            shape = MaterialTheme.shapes.small,
        ) {
            Text(stringResource(if (checking) R.string.api_opensky_checking else R.string.api_opensky_check))
        }
        if (showGuide) {
            Text(stringResource(R.string.os_guide322), style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = {
                linkFailed = runCatching { handler.openUri("https://openskynetwork.github.io/opensky-api/rest.html") }.isFailure
            }, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.api_opensky_docs)) }
            TextButton(onClick = {
                linkFailed = runCatching { handler.openUri("https://opensky-network.org/about/terms-of-use") }.isFailure
            }, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.api_opensky_terms)) }
        }
        TextButton(onClick = {
            linkFailed = runCatching { handler.openUri("https://map.opensky-network.org/") }.isFailure
        }, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.api_opensky_map)) }
        if (linkFailed) Text(stringResource(R.string.airport_link_unavailable), color = MaterialTheme.colorScheme.error)
    }
}

@Composable
private fun VariFlightSourceSettings(
    saved: ApiKeys,
    draft: ApiKeys,
    onChange: (ApiKeys) -> Unit,
    onCheck: suspend (ApiKeys) -> Int,
    showGuide: Boolean,
) {
    val scope = rememberCoroutineScope()
    val handler = LocalUriHandler.current
    val url = draft.variFlightProxyUrl
    val token = draft.variFlightProxyToken
    val valid = com.skyguard.flight.VariFlightDirectConfig.from(url, token) != null || ProxyConfig.from(url, token) != null
    var result by remember(url, token) { mutableStateOf<Int?>(null) }
    var checking by remember(url, token) { mutableStateOf(false) }
    val context = LocalContext.current
    fun check() {
        checking = true
        scope.launch {
            try {
                result = onCheck(draft)
            } finally {
                checking = false
            }
        }
    }
    val lanPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) check() else result = R.string.api_opensky_lan_permission
    }
    val setupStatus = when {
        url.isBlank() && token.isBlank() -> R.string.api_variflight_disabled
        !valid -> R.string.api_variflight_invalid
        url.trim() != saved.variFlightProxyUrl || token.trim() != saved.variFlightProxyToken || draft.variFlightEnabled != saved.variFlightEnabled -> R.string.api_key_unsaved
        !draft.variFlightEnabled -> R.string.api_variflight_disabled
        else -> R.string.api_variflight_configured
    }
    Column {
        androidx.compose.material3.FilterChip(
            selected = draft.variFlightEnabled,
            onClick = { onChange(draft.copy(variFlightEnabled = !draft.variFlightEnabled)) },
            shape = androidx.compose.foundation.shape.RoundedCornerShape(0.dp),
            label = { Text("VariFlight") },
        )
        Text(stringResource(R.string.api_variflight_description), style = MaterialTheme.typography.bodySmall)
        OutlinedTextField(
            value = url,
            onValueChange = { onChange(draft.copy(variFlightProxyUrl = it)) },
            label = { Text(stringResource(R.string.api_variflight_url)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = token,
            onValueChange = { onChange(draft.copy(variFlightProxyToken = it)) },
            label = { Text(stringResource(R.string.api_variflight_token)) },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            tr(
                    "Экстренный режим (без Docker): Укажите ключи прямо в поле «Токен» (через запятую, если несколько), а в поле URL укажите https://ai.variflight.com/servers/aviation/mcp или оставьте пустым. Кнопка «Проверить подключение» вызывает tools/list для проверки ключа. VariFlight используется при поиске рейсов («Поиск → Найти рейс») и по красной кнопке «Усилить данные» в карточке рейса.",
                    "Emergency mode (without Docker): enter the keys in the Token field, separated by commas if there are several, and enter https://ai.variflight.com/servers/aviation/mcp in the URL field or leave it empty. The Check connection button calls tools/list to test the key. VariFlight is used when you search for flights (Search → Find flight) and by the red Boost data button on a flight card.",
                ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(stringResource(result ?: setupStatus), style = MaterialTheme.typography.bodySmall)
        TextButton(
            onClick = {
                val host = ProxyConfig.from(url, token)?.baseUrl?.host.orEmpty()
                if (Build.VERSION.SDK_INT >= 37 && requiresLocalNetworkPermission(host) &&
                    context.checkSelfPermission(Manifest.permission.ACCESS_LOCAL_NETWORK) != PackageManager.PERMISSION_GRANTED) {
                    lanPermission.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
                } else check()
            },
            enabled = valid && !checking,
            shape = MaterialTheme.shapes.small,
        ) {
            Text(stringResource(if (checking) R.string.api_variflight_checking else R.string.api_variflight_check))
        }
        if (showGuide) {
            Text(stringResource(R.string.api_variflight_steps), style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = { runCatching { handler.openUri("https://ai.variflight.com/docs/aviation") } }, shape = MaterialTheme.shapes.small) {
                Text(stringResource(R.string.api_variflight_docs))
            }
        }
    }
}

@Composable
private fun ApiSourceField(
    name: Int,
    saved: String,
    value: String,
    onChange: (String) -> Unit,
    showGuide: Boolean,
    instructions: Int,
    officialUrl: String,
) {
    val uriHandler = LocalUriHandler.current
    var linkFailed by rememberSaveable { mutableStateOf(false) }
    val state = when {
        value.trim() != saved -> R.string.api_key_unsaved
        saved.isBlank() -> R.string.api_key_missing
        else -> R.string.api_key_saved
    }
    Column {
        OutlinedTextField(
            value = value,
            onValueChange = onChange,
            label = { Text(stringResource(name)) },
            supportingText = { Text(stringResource(state)) },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        if (showGuide) {
            Text(stringResource(instructions), style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = { linkFailed = runCatching { uriHandler.openUri(officialUrl) }.isFailure }, shape = MaterialTheme.shapes.small) {
                Text(stringResource(R.string.api_open_portal))
            }
            if (linkFailed) Text(stringResource(R.string.airport_link_unavailable), color = MaterialTheme.colorScheme.error)
        }
    }
}
