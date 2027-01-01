package com.skyguard.flight

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.gson.Gson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Зашифрованный экспорт/импорт только API-ключей (.skyobs-keys) для Web, Telegram Mini App и Android.
 * Формат 1-в-1 совместим с skyguard-web/skyobs-backup.mjs ("SkyKey01" + 16B salt + 12B IV + AES-256-GCM).
 */
internal object ApiKeysBackup {
    private val header = "SkyKey01".toByteArray(Charsets.UTF_8)
    private const val limit = 65536
    const val MIN_PERSONAL_PASSWORD = 12
    const val MIN_TESTER_PASSWORD = 4

    data class KeyEntry(val key: String, val mode: String = "gateway")

    fun exportMap(keys: ApiKeys): Map<String, KeyEntry> = buildMap {
        keys.oagKey.trim().takeIf(String::isNotEmpty)?.let { put("oag", KeyEntry(it)) }
        keys.rapidApi.trim().takeIf(String::isNotEmpty)?.let { put("rapid", KeyEntry(it)) }
        keys.yandex.trim().takeIf(String::isNotEmpty)?.let { put("yandex", KeyEntry(it)) }
        keys.skyLinkKey.trim().takeIf(String::isNotEmpty)?.let { put("skylink", KeyEntry(it)) }
        keys.variFlightKey.trim().takeIf(String::isNotEmpty)?.let { put("variflight", KeyEntry(it)) }
        keys.variFlightMcpKey.trim().takeIf(String::isNotEmpty)?.let { put("variflight_mcp", KeyEntry(it)) }
    }

    fun applyImported(base: ApiKeys, imported: Map<String, KeyEntry>): ApiKeys {
        var out = base
        imported["oag"]?.key?.trim()?.takeIf(String::isNotEmpty)?.let { out = out.copy(oagKey = it, oagEnabled = true) }
        imported["rapid"]?.key?.trim()?.takeIf(String::isNotEmpty)?.let { out = out.copy(rapidApi = it) }
        imported["yandex"]?.key?.trim()?.takeIf(String::isNotEmpty)?.let { out = out.copy(yandex = it) }
        imported["skylink"]?.key?.trim()?.takeIf(String::isNotEmpty)?.let { out = out.copy(skyLinkKey = it) }
        val importedMcp = imported["variflight_mcp"]?.key?.trim()?.takeIf(String::isNotEmpty)
        val importedApi = imported["variflight"]?.key?.trim()?.takeIf(String::isNotEmpty)
        if (importedMcp != null) {
            out = out.copy(variFlightMcpKey = importedMcp)
        }
        if (importedApi != null) {
            val parts = importedApi.split(',', ';', '\n', '\r').map { it.trim() }.filter(String::isNotEmpty)
            val mcpParts = parts.filter { isVariFlightBearerKey(it.replace(Regex("^Bearer\\s+", RegexOption.IGNORE_CASE), "")) }
            val apiParts = parts.filterNot { isVariFlightBearerKey(it.replace(Regex("^Bearer\\s+", RegexOption.IGNORE_CASE), "")) }
            if (importedMcp == null && mcpParts.isNotEmpty()) {
                out = out.copy(variFlightMcpKey = mcpParts.joinToString(","))
            }
            if (apiParts.isNotEmpty()) {
                out = out.copy(variFlightKey = apiParts.joinToString(","), variFlightUseProxy = false)
            }
        }
        return out
    }

    private fun cipher(mode: Int, password: String, salt: ByteArray, iv: ByteArray): Cipher {
        val spec = PBEKeySpec(password.toCharArray(), salt, 600000, 256)
        val key = try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
        return Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
            key.fill(0)
            updateAAD(header)
        }
    }

    fun encode(keys: ApiKeys, password: String): ByteArray =
        encodeMap(exportMap(keys), password, MIN_PERSONAL_PASSWORD)

    fun encodeTesterKeys(keys: Map<String, KeyEntry>, password: String): ByteArray =
        encodeMap(keys, password, MIN_TESTER_PASSWORD)

    private fun encodeMap(map: Map<String, KeyEntry>, password: String, minPasswordLength: Int): ByteArray {
        val clean = buildMap {
            listOf("oag", "rapid", "yandex", "variflight", "variflight_mcp", "skylink").forEach { id ->
                map[id]?.key?.trim()?.takeIf(String::isNotEmpty)?.let { put(id, KeyEntry(it, map[id]?.mode ?: "gateway")) }
            }
        }
        require(password.length >= minPasswordLength && clean.isNotEmpty())
        val random = SecureRandom()
        val salt = ByteArray(16).also(random::nextBytes)
        val iv = ByteArray(12).also(random::nextBytes)
        val payload = Gson().toJson(clean).toByteArray(Charsets.UTF_8)
        require(payload.size + 52 <= limit)
        return header + salt + iv + cipher(Cipher.ENCRYPT_MODE, password, salt, iv).doFinal(payload)
    }

    fun encodePlainJson(keys: ApiKeys): ByteArray {
        val map = exportMap(keys)
        require(map.isNotEmpty())
        val payload = linkedMapOf(
            "format" to "skyobs-keys-plain-1",
            "keys" to map,
        )
        return Gson().toJson(payload).toByteArray(Charsets.UTF_8)
    }

    fun decode(bytes: ByteArray, password: String): Map<String, KeyEntry> {
        require(password.isNotEmpty())
        require(bytes.size in 53..limit && bytes.copyOfRange(0, 8).contentEquals(header))
        val plain = cipher(Cipher.DECRYPT_MODE, password, bytes.copyOfRange(8, 24), bytes.copyOfRange(24, 36))
            .doFinal(bytes, 36, bytes.size - 36)
        val type = object : com.google.gson.reflect.TypeToken<Map<String, KeyEntry>>() {}.type
        val parsed: Map<String, KeyEntry> = Gson().fromJson(plain.toString(Charsets.UTF_8), type)
        require(parsed.isNotEmpty())
        return parsed
    }

    fun sanitizeTesterFileName(label: String): String {
        val clean = label.trim().replace(Regex("[^A-Za-z0-9а-яА-ЯёЁ._-]+"), "-").trim('-', '.', '_')
        return if (clean.isBlank()) "SkyObs-tester.skyobs-keys" else "SkyObs-$clean.skyobs-keys"
    }

    fun keySourceLabels(map: Map<String, KeyEntry>): String =
        map.keys.joinToString(", ") {
            when (it) {
                "oag" -> "OAG"
                "rapid" -> "AeroDataBox"
                "yandex" -> tr("Яндекс", "Yandex")
                "skylink" -> "SkyLink"
                "variflight" -> "VariFlight API"
                "variflight_mcp" -> "VariFlight MCP"
                else -> it.uppercase()
            }
        }
}

@Composable
internal fun ApiKeysBackupPanel(keys: ApiKeys) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val exportable = remember(keys) { ApiKeysBackup.exportMap(keys) }
    var dialogOpen by remember { mutableStateOf(false) }
    var plainDialogOpen by remember { mutableStateOf(false) }
    var password by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }
    var working by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }

    fun reset() {
        dialogOpen = false
        password = ""
        repeat = ""
    }

    val createLauncher = rememberLauncherForActivityResult(CreateDocument("application/octet-stream")) { uri ->
        val secret = password
        reset()
        if (uri == null) {
            status = tr("Экспорт отменён.", "Export canceled.")
            return@rememberLauncherForActivityResult
        }
        if (secret.length < ApiKeysBackup.MIN_PERSONAL_PASSWORD) {
            status = tr("Пароль должен быть не короче 12 символов.", "The password must be at least 12 characters.")
            return@rememberLauncherForActivityResult
        }
        working = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val data = ApiKeysBackup.encode(keys, secret)
                    requireNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { it.write(data) }
                }
                BackupReminder.markSaved(context, BackupKind.KEYS)
                status = tr("Файл .skyobs-keys сохранён (ключей: %1\$s). Загружайте в браузер и Telegram.", ".skyobs-keys file saved (keys: %1\$s). You can load it in the browser and Telegram.").format(java.util.Locale.ROOT, exportable.size)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                status = tr("Не удалось сохранить файл ключей.", "Couldn't save the key file.")
            } finally {
                working = false
            }
        }
    }

    val plainCreateLauncher = rememberLauncherForActivityResult(CreateDocument("application/json")) { uri ->
        plainDialogOpen = false
        if (uri == null) {
            status = tr("Экспорт открытого JSON отменён.", "Plain JSON export canceled.")
            return@rememberLauncherForActivityResult
        }
        working = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val data = ApiKeysBackup.encodePlainJson(keys)
                    requireNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { it.write(data) }
                }
                status = tr("Открытый JSON сохранён (ключей: %1\$s). Удалите файл после передачи клиенту.", "Plain JSON saved (keys: %1\$s). Delete the file after giving it to the client.").format(java.util.Locale.ROOT, exportable.size)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                status = tr("Не удалось сохранить JSON-файл ключей.", "Couldn't save the JSON key file.")
            } finally {
                working = false
            }
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(tr("Перенос ключей в браузер и Telegram", "Move keys to the browser and Telegram"), style = MaterialTheme.typography.titleSmall)
        Text(
            if (Edition.play) tr("Зашифрованный файл .skyobs-keys с вашими ключами. Без пароля его не открыть.", "An encrypted .skyobs-keys file with your keys. It can't be opened without the password.")
            else tr("Зашифрованный файл .skyobs-keys (OAG, AeroDataBox, Яндекс) — можно загружать сколько угодно раз. OpenSky client_secret в файл не включается.", "Encrypted .skyobs-keys file (OAG, AeroDataBox, Yandex). You can load it any number of times. The OpenSky client_secret is not included."),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                enabled = !working && exportable.isNotEmpty(),
                onClick = { dialogOpen = true },
                shape = MaterialTheme.shapes.small,
            ) {
                Text(if (working) tr("Шифрование…", "Encrypting…") else tr("Выгрузить .skyobs-keys (%1\$s)", "Export .skyobs-keys (%1\$s)").format(java.util.Locale.ROOT, exportable.size))
            }
        }
        if (!Edition.play) TextButton(
            enabled = !working && exportable.isNotEmpty(),
            onClick = { plainDialogOpen = true },
            shape = MaterialTheme.shapes.small,
        ) {
            Text(tr("Выдать клиенту (JSON без пароля)", "Give to a client (JSON without a password)"))
        }
        if (status.isNotBlank()) {
            Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
        }
    }

    if (dialogOpen) {
        AlertDialog(
            onDismissRequest = { reset() },
            title = { Text(tr("Экспорт ключей (.skyobs-keys)", "Export keys (.skyobs-keys)")) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        tr("В файл попадут: %1\$s. Придумайте пароль от 12 символов — без него файл не расшифровать.", "The file will contain: %1\$s. Choose a password of at least 12 characters. The file can't be opened without it.").format(java.util.Locale.ROOT, ApiKeysBackup.keySourceLabels(exportable)),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it.take(256) },
                        label = { Text(tr("Пароль", "Password")) },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                    )
                    OutlinedTextField(
                        value = repeat,
                        onValueChange = { repeat = it.take(256) },
                        label = { Text(tr("Повторите пароль", "Repeat the password")) },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = password.length >= ApiKeysBackup.MIN_PERSONAL_PASSWORD && password == repeat,
                    onClick = { createLauncher.launch("SkyObs-keys.skyobs-keys") },
                    shape = MaterialTheme.shapes.small,
                ) {
                    Text(tr("Сохранить файл", "Save file"))
                }
            },
            dismissButton = {
                TextButton(onClick = { reset() }, shape = MaterialTheme.shapes.small) { Text(tr("Отмена", "Cancel")) }
            },
        )
    }

    if (plainDialogOpen) {
        AlertDialog(
            onDismissRequest = { plainDialogOpen = false },
            title = { Text(tr("Экспорт JSON без пароля", "Export JSON without a password")) },
            text = {
                Text(
                    tr("Внимание: ключи (%1\$s) будут сохранены В ОТКРЫТОМ ВИДЕ без шифрования!\n\nНе отправляйте файл в открытых чатах и удалите его после импорта клиентом. Для личного хранения используйте .skyobs-keys.", "Warning: the keys (%1\$s) will be saved AS PLAIN TEXT, without encryption.\n\nDon't send the file in open chats, and delete it once the client has imported it. For your own storage, use .skyobs-keys.").format(java.util.Locale.ROOT, ApiKeysBackup.keySourceLabels(exportable)),
                    style = MaterialTheme.typography.bodySmall,
                )
            },
            confirmButton = {
                TextButton(onClick = { plainCreateLauncher.launch("SkyObs-client-keys.json") }, shape = MaterialTheme.shapes.small) {
                    Text(tr("Сохранить JSON", "Save JSON"))
                }
            },
            dismissButton = {
                TextButton(onClick = { plainDialogOpen = false }, shape = MaterialTheme.shapes.small) { Text(tr("Отмена", "Cancel")) }
            },
        )
    }
}

/**
 * Рабочая вкладка «Ключи для тестеров»:
 *  • Импорт .skyobs-keys (только ключи, рейсы/талоны/бэкапы не затрагиваются).
 *  • Выпуск файла ключей с простым паролем (от 4 символов) — не перезаписывает ваши личные ключи.
 */
@Composable
internal fun TesterKeysTabPanel(
    currentKeys: ApiKeys,
    onApplyImportedKeys: (ApiKeys) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // --- Импорт ---
    var pendingImportBytes by remember { mutableStateOf<ByteArray?>(null) }
    var importPassword by remember { mutableStateOf("") }
    var importPreview by remember { mutableStateOf<Map<String, ApiKeysBackup.KeyEntry>?>(null) }
    var importError by remember { mutableStateOf("") }
    var importWorking by remember { mutableStateOf(false) }

    val openKeysLauncher = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val bytes = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
            }
            if (bytes == null || bytes.size < 53) {
                importError = tr("Не удалось прочитать файл .skyobs-keys.", "Couldn't read the .skyobs-keys file.")
            } else {
                pendingImportBytes = bytes
                importPassword = ""
                importError = ""
            }
        }
    }

    // --- Генератор файла для тестера ---
    var testerLabel by remember { mutableStateOf("") }
    var oagKey by remember { mutableStateOf("") }
    var rapidKey by remember { mutableStateOf("") }
    var yandexKey by remember { mutableStateOf("") }
    var simplePassword by remember { mutableStateOf("") }
    var exportWorking by remember { mutableStateOf(false) }
    var exportStatus by remember { mutableStateOf("") }
    var lastFileName by remember { mutableStateOf("") }
    var lastPassword by remember { mutableStateOf("") }
    var copiedNote by remember { mutableStateOf(false) }

    LaunchedEffect(copiedNote) {
        if (copiedNote) {
            kotlinx.coroutines.delay(1500)
            copiedNote = false
        }
    }

    val draftMap = buildMap {
        oagKey.trim().takeIf(String::isNotEmpty)?.let { put("oag", ApiKeysBackup.KeyEntry(it)) }
        rapidKey.trim().takeIf(String::isNotEmpty)?.let { put("rapid", ApiKeysBackup.KeyEntry(it)) }
        yandexKey.trim().takeIf(String::isNotEmpty)?.let { put("yandex", ApiKeysBackup.KeyEntry(it)) }
    }

    val saveTesterKeysLauncher = rememberLauncherForActivityResult(CreateDocument("application/octet-stream")) { uri ->
        if (uri == null) {
            exportStatus = tr("Сохранение отменено.", "Saving canceled.")
            return@rememberLauncherForActivityResult
        }
        val secret = simplePassword
        val fileName = ApiKeysBackup.sanitizeTesterFileName(testerLabel)
        val keysSnapshot = draftMap
        exportWorking = true
        exportStatus = ""
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val data = ApiKeysBackup.encodeTesterKeys(keysSnapshot, secret)
                    requireNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { it.write(data) }
                }
                lastFileName = fileName
                lastPassword = secret
                exportStatus = tr("Готово: %1\$s (ключей: %2\$s — %3\$s).", "Done: %1\$s (keys: %2\$s, %3\$s).").format(java.util.Locale.ROOT, fileName, keysSnapshot.size, ApiKeysBackup.keySourceLabels(keysSnapshot))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                exportStatus = tr("Не удалось сохранить файл ключей.", "Couldn't save the key file.")
            } finally {
                exportWorking = false
            }
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 1. Импорт ключей (для тестеров)
        Surface(
            shape = MaterialTheme.shapes.small,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Outlined.UploadFile, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                    Text(tr("Импорт ключей (.skyobs-keys)", "Import keys (.skyobs-keys)"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                }
                Text(
                    tr("Загружаются только ключи источников. Ваши рейсы, талоны, архив и статистика не изменяются.", "Only source keys are loaded. Your flights, passes, archive and statistics don't change."),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedButton(
                    onClick = { openKeysLauncher.launch(arrayOf("*/*")) },
                    enabled = !importWorking,
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.small,
                ) {
                    Text(tr("Выбрать файл .skyobs-keys", "Choose a .skyobs-keys file"))
                }
                if (importError.isNotBlank()) {
                    Text(importError, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        }

        if (!Edition.play) HorizontalDivider()

        // 2. Выдача ключей тестеру (отдельная песочница)
        if (!Edition.play) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Outlined.Key, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                Text(tr("Выдать файл тестеру", "Give a file to a tester"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            }
            Text(
                tr("Отдельная форма — ваши личные ключи не меняются. В файл попадают только вписанные ниже ключи (без рейсов и бэкапов). OpenSky client_secret сюда не включается.", "This is a separate form, so your own keys don't change. The file contains only the keys entered below, without flights or backups. The OpenSky client_secret is not included."),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(
                    onClick = {
                        oagKey = currentKeys.oagKey
                        rapidKey = currentKeys.rapidApi
                        yandexKey = currentKeys.yandex
                    },
                    shape = MaterialTheme.shapes.small,
                ) { Text(tr("Подставить мои", "Use mine")) }
                TextButton(
                    onClick = {
                        testerLabel = ""
                        oagKey = ""
                        rapidKey = ""
                        yandexKey = ""
                        simplePassword = ""
                        exportStatus = ""
                    },
                    shape = MaterialTheme.shapes.small,
                ) { Text(tr("Очистить", "Clear")) }
            }
            OutlinedTextField(
                value = testerLabel,
                onValueChange = { testerLabel = it.take(32) },
                label = { Text(tr("Метка тестера (имя файла)", "Tester label (file name)")) },
                placeholder = { Text("alex") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = oagKey,
                onValueChange = { oagKey = it.take(256) },
                label = { Text("OAG Subscription Key") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = rapidKey,
                onValueChange = { rapidKey = it.take(256) },
                label = { Text("AeroDataBox (RapidAPI) Key") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = yandexKey,
                onValueChange = { yandexKey = it.take(256) },
                label = { Text(tr("Яндекс Расписания Key", "Yandex Schedules key")) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = simplePassword,
                onValueChange = { simplePassword = it.take(128) },
                label = { Text(tr("Простой пароль (от 4 символов)", "Simple password (4 characters or more)")) },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                tr("Простой пароль подходит только для передачи тестеру. Для личного хранения используйте экспорт от 12 символов во вкладке «Источники».", "A simple password is only for passing the file to a tester. For your own storage, use the 12-character export on the Sources tab."),
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(
                enabled = !exportWorking && draftMap.isNotEmpty() && simplePassword.length >= ApiKeysBackup.MIN_TESTER_PASSWORD,
                onClick = { saveTesterKeysLauncher.launch(ApiKeysBackup.sanitizeTesterFileName(testerLabel)) },
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.small,
            ) {
                Text(
                    if (exportWorking) tr("Шифрование…", "Encrypting…")
                    else tr("Создать .skyobs-keys (%1\$s)", "Create .skyobs-keys (%1\$s)").format(java.util.Locale.ROOT, draftMap.size),
                )
            }
            if (exportStatus.isNotBlank()) {
                Text(exportStatus, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
            if (lastFileName.isNotBlank() && lastPassword.isNotBlank()) {
                val note = tr("SkyObs: откройте Настройки → Ключи → Импорт .skyobs-keys, выберите %1\$s и введите пароль: %2\$s (рейсы и личные данные не затрагиваются).", "SkyObs: open Settings → Keys → Import .skyobs-keys, choose %1\$s and enter the password: %2\$s (flights and personal data are not affected).").format(java.util.Locale.ROOT, lastFileName, lastPassword)
                OutlinedButton(
                    onClick = {
                        val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cb?.setPrimaryClip(ClipData.newPlainText("SkyObs keys", note))
                        copiedNote = true
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.small,
                ) {
                    Icon(
                        if (copiedNote) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(if (copiedNote) tr("Памятка скопирована", "Instructions copied") else tr("Скопировать памятку тестеру", "Copy instructions for the tester"))
                }
            }
        }
    }

    // Диалог ввода пароля для импорта
    pendingImportBytes?.let { bytes ->
        AlertDialog(
            onDismissRequest = { pendingImportBytes = null; importPassword = "" },
            title = { Text(tr("Пароль от файла ключей", "Key file password")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (Edition.play) tr("Введите пароль, с которым сохраняли файл:", "Enter the password you saved the file with:")
                    else tr("Введите пароль, который передал владелец SkyObs:", "Enter the password you got from the SkyObs owner:"), style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(
                        value = importPassword,
                        onValueChange = { importPassword = it.take(128) },
                        label = { Text(tr("Пароль", "Password")) },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                    )
                    if (importError.isNotBlank()) {
                        Text(importError, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !importWorking,
                    onClick = {
                        val pwd = importPassword
                        importWorking = true
                        importError = ""
                        scope.launch {
                            val decoded = withContext(Dispatchers.IO) {
                                runCatching { ApiKeysBackup.decode(bytes, pwd) }.getOrNull()
                            }
                            importWorking = false
                            if (decoded == null) {
                                importError = tr("Неверный пароль или повреждённый файл.", "Wrong password or damaged file.")
                            } else {
                                pendingImportBytes = null
                                importPassword = ""
                                importPreview = decoded
                            }
                        }
                    },
                    shape = MaterialTheme.shapes.small,
                ) { Text(if (importWorking) tr("Проверка…", "Checking…") else tr("Расшифровать", "Decrypt")) }
            },
            dismissButton = {
                TextButton(onClick = { pendingImportBytes = null; importPassword = "" }, shape = MaterialTheme.shapes.small) { Text(tr("Отмена", "Cancel")) }
            },
        )
    }

    // Подтверждение импорта (превью источников)
    importPreview?.let { map ->
        AlertDialog(
            onDismissRequest = { importPreview = null },
            title = { Text(tr("Подтвердите импорт ключей", "Confirm the key import")) },
            text = {
                Text(
                    tr("Будут обновлены ключи: %1\$s.\n\nРейсы, посадочные талоны, архив и статистика останутся без изменений.", "These keys will be updated: %1\$s.\n\nFlights, boarding passes, the archive and statistics stay as they are.").format(java.util.Locale.ROOT, ApiKeysBackup.keySourceLabels(map)),
                    style = MaterialTheme.typography.bodySmall,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        importPreview = null
                        val updated = ApiKeysBackup.applyImported(currentKeys, map)
                        onApplyImportedKeys(updated)
                        exportStatus = tr("Импортированы ключи: %1\$s.", "Keys imported: %1\$s.").format(java.util.Locale.ROOT, ApiKeysBackup.keySourceLabels(map))
                    },
                    shape = MaterialTheme.shapes.small,
                ) { Text(tr("Применить", "Apply")) }
            },
            dismissButton = {
                TextButton(onClick = { importPreview = null }, shape = MaterialTheme.shapes.small) { Text(tr("Отмена", "Cancel")) }
            },
        )
    }
}
