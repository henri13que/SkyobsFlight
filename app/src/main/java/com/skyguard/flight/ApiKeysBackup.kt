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
import androidx.compose.foundation.shape.RoundedCornerShape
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
    }

    fun applyImported(base: ApiKeys, imported: Map<String, KeyEntry>): ApiKeys {
        var out = base
        imported["oag"]?.key?.trim()?.takeIf(String::isNotEmpty)?.let { out = out.copy(oagKey = it, oagEnabled = true) }
        imported["rapid"]?.key?.trim()?.takeIf(String::isNotEmpty)?.let { out = out.copy(rapidApi = it) }
        imported["yandex"]?.key?.trim()?.takeIf(String::isNotEmpty)?.let { out = out.copy(yandex = it) }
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
            listOf("oag", "rapid", "yandex").forEach { id ->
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
                "yandex" -> "Яндекс"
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
            status = "Экспорт отменён."
            return@rememberLauncherForActivityResult
        }
        if (secret.length < ApiKeysBackup.MIN_PERSONAL_PASSWORD) {
            status = "Пароль должен быть не короче 12 символов."
            return@rememberLauncherForActivityResult
        }
        working = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val data = ApiKeysBackup.encode(keys, secret)
                    requireNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { it.write(data) }
                }
                status = "Файл .skyobs-keys сохранён (ключей: ${exportable.size}). Загружайте в браузер и Telegram."
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                status = "Не удалось сохранить файл ключей."
            } finally {
                working = false
            }
        }
    }

    val plainCreateLauncher = rememberLauncherForActivityResult(CreateDocument("application/json")) { uri ->
        plainDialogOpen = false
        if (uri == null) {
            status = "Экспорт открытого JSON отменён."
            return@rememberLauncherForActivityResult
        }
        working = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val data = ApiKeysBackup.encodePlainJson(keys)
                    requireNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { it.write(data) }
                }
                status = "Открытый JSON сохранён (ключей: ${exportable.size}). Удалите файл после передачи клиенту."
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                status = "Не удалось сохранить JSON-файл ключей."
            } finally {
                working = false
            }
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        HorizontalDivider()
        Text("Перенос ключей в браузер и Telegram", style = MaterialTheme.typography.titleSmall)
        Text(
            "Зашифрованный файл .skyobs-keys (OAG, AeroDataBox, Яндекс) — можно загружать сколько угодно раз. OpenSky client_secret в файл не включается.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                enabled = !working && exportable.isNotEmpty(),
                onClick = { dialogOpen = true },
            ) {
                Text(if (working) "Шифрование…" else "Выгрузить .skyobs-keys (${exportable.size})")
            }
        }
        TextButton(
            enabled = !working && exportable.isNotEmpty(),
            onClick = { plainDialogOpen = true },
        ) {
            Text("Выдать клиенту (JSON без пароля)")
        }
        if (status.isNotBlank()) {
            Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
        }
    }

    if (dialogOpen) {
        AlertDialog(
            onDismissRequest = { reset() },
            title = { Text("Экспорт ключей (.skyobs-keys)") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "В файл попадут: ${ApiKeysBackup.keySourceLabels(exportable)}. Придумайте пароль от 12 символов — без него файл не расшифровать.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it.take(256) },
                        label = { Text("Пароль") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                    )
                    OutlinedTextField(
                        value = repeat,
                        onValueChange = { repeat = it.take(256) },
                        label = { Text("Повторите пароль") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = password.length >= ApiKeysBackup.MIN_PERSONAL_PASSWORD && password == repeat,
                    onClick = { createLauncher.launch("SkyObs-keys.skyobs-keys") },
                ) {
                    Text("Сохранить файл")
                }
            },
            dismissButton = {
                TextButton(onClick = { reset() }) { Text("Отмена") }
            },
        )
    }

    if (plainDialogOpen) {
        AlertDialog(
            onDismissRequest = { plainDialogOpen = false },
            title = { Text("Экспорт JSON без пароля") },
            text = {
                Text(
                    "Внимание: ключи (${ApiKeysBackup.keySourceLabels(exportable)}) будут сохранены В ОТКРЫТОМ ВИДЕ без шифрования!\n\nНе отправляйте файл в открытых чатах и удалите его после импорта клиентом. Для личного хранения используйте .skyobs-keys.",
                    style = MaterialTheme.typography.bodySmall,
                )
            },
            confirmButton = {
                TextButton(onClick = { plainCreateLauncher.launch("SkyObs-client-keys.json") }) {
                    Text("Сохранить JSON")
                }
            },
            dismissButton = {
                TextButton(onClick = { plainDialogOpen = false }) { Text("Отмена") }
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
                importError = "Не удалось прочитать файл .skyobs-keys."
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
            exportStatus = "Сохранение отменено."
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
                exportStatus = "Готово: $fileName (ключей: ${keysSnapshot.size} — ${ApiKeysBackup.keySourceLabels(keysSnapshot)})."
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                exportStatus = "Не удалось сохранить файл ключей."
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
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Outlined.UploadFile, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                    Text("Импорт ключей (.skyobs-keys)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                }
                Text(
                    "Загружаются только ключи источников. Ваши рейсы, талоны, архив и статистика не изменяются.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedButton(
                    onClick = { openKeysLauncher.launch(arrayOf("*/*")) },
                    enabled = !importWorking,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Выбрать файл .skyobs-keys")
                }
                if (importError.isNotBlank()) {
                    Text(importError, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        }

        HorizontalDivider()

        // 2. Выдача ключей тестеру (отдельная песочница)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Outlined.Key, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                Text("Выдать файл тестеру", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            }
            Text(
                "Отдельная форма — ваши личные ключи не меняются. В файл попадают только вписанные ниже ключи (без рейсов и бэкапов). OpenSky client_secret сюда не включается.",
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
                ) { Text("Подставить мои") }
                TextButton(
                    onClick = {
                        testerLabel = ""
                        oagKey = ""
                        rapidKey = ""
                        yandexKey = ""
                        simplePassword = ""
                        exportStatus = ""
                    },
                ) { Text("Очистить") }
            }
            OutlinedTextField(
                value = testerLabel,
                onValueChange = { testerLabel = it.take(32) },
                label = { Text("Метка тестера (имя файла)") },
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
                label = { Text("Яндекс Расписания Key") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = simplePassword,
                onValueChange = { simplePassword = it.take(128) },
                label = { Text("Простой пароль (от 4 символов)") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                "Простой пароль подходит только для передачи тестеру. Для личного хранения используйте экспорт от 12 символов во вкладке «Источники».",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(
                enabled = !exportWorking && draftMap.isNotEmpty() && simplePassword.length >= ApiKeysBackup.MIN_TESTER_PASSWORD,
                onClick = { saveTesterKeysLauncher.launch(ApiKeysBackup.sanitizeTesterFileName(testerLabel)) },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    if (exportWorking) "Шифрование…"
                    else "Создать .skyobs-keys (${draftMap.size})",
                )
            }
            if (exportStatus.isNotBlank()) {
                Text(exportStatus, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
            if (lastFileName.isNotBlank() && lastPassword.isNotBlank()) {
                val note = "SkyObs: откройте Настройки → Ключи → Импорт .skyobs-keys, выберите $lastFileName и введите пароль: $lastPassword (рейсы и личные данные не затрагиваются)."
                OutlinedButton(
                    onClick = {
                        val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cb?.setPrimaryClip(ClipData.newPlainText("SkyObs keys", note))
                        copiedNote = true
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(
                        if (copiedNote) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(if (copiedNote) "Памятка скопирована" else "Скопировать памятку тестеру")
                }
            }
        }
    }

    // Диалог ввода пароля для импорта
    pendingImportBytes?.let { bytes ->
        AlertDialog(
            onDismissRequest = { pendingImportBytes = null; importPassword = "" },
            title = { Text("Пароль от файла ключей") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Введите пароль, который передал владелец SkyObs:", style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(
                        value = importPassword,
                        onValueChange = { importPassword = it.take(128) },
                        label = { Text("Пароль") },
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
                    enabled = !importWorking && importPassword.isNotEmpty(),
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
                                importError = "Неверный пароль или повреждённый файл."
                            } else {
                                pendingImportBytes = null
                                importPassword = ""
                                importPreview = decoded
                            }
                        }
                    },
                ) { Text(if (importWorking) "Проверка…" else "Расшифровать") }
            },
            dismissButton = {
                TextButton(onClick = { pendingImportBytes = null; importPassword = "" }) { Text("Отмена") }
            },
        )
    }

    // Подтверждение импорта (превью источников)
    importPreview?.let { map ->
        AlertDialog(
            onDismissRequest = { importPreview = null },
            title = { Text("Подтвердите импорт ключей") },
            text = {
                Text(
                    "Будут обновлены ключи: ${ApiKeysBackup.keySourceLabels(map)}.\n\nРейсы, посадочные талоны, архив и статистика останутся без изменений.",
                    style = MaterialTheme.typography.bodySmall,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        importPreview = null
                        val updated = ApiKeysBackup.applyImported(currentKeys, map)
                        onApplyImportedKeys(updated)
                        exportStatus = "Импортированы ключи: ${ApiKeysBackup.keySourceLabels(map)}."
                    },
                ) { Text("Применить") }
            },
            dismissButton = {
                TextButton(onClick = { importPreview = null }) { Text("Отмена") }
            },
        )
    }
}
