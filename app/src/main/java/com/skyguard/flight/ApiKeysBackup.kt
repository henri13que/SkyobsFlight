package com.skyguard.flight

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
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
 * Зашифрованный экспорт API-ключей (.skyobs-keys) для многоразовой загрузки в Web и Telegram Mini App.
 * Формат 1-в-1 совместим с skyguard-web/skyobs-backup.mjs ("SkyKey01" + 16B salt + 12B IV + AES-256-GCM).
 */
internal object ApiKeysBackup {
    private val header = "SkyKey01".toByteArray(Charsets.UTF_8)
    private const val limit = 65536

    data class KeyEntry(val key: String, val mode: String = "gateway")

    fun exportMap(keys: ApiKeys): Map<String, KeyEntry> = buildMap {
        keys.oagKey.trim().takeIf(String::isNotEmpty)?.let { put("oag", KeyEntry(it)) }
        keys.rapidApi.trim().takeIf(String::isNotEmpty)?.let { put("rapid", KeyEntry(it)) }
        keys.yandex.trim().takeIf(String::isNotEmpty)?.let { put("yandex", KeyEntry(it)) }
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

    fun encode(keys: ApiKeys, password: String): ByteArray {
        val map = exportMap(keys)
        require(password.length >= 12 && map.isNotEmpty())
        val random = SecureRandom()
        val salt = ByteArray(16).also(random::nextBytes)
        val iv = ByteArray(12).also(random::nextBytes)
        val payload = Gson().toJson(map).toByteArray(Charsets.UTF_8)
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
        require(bytes.size in 53..limit && bytes.copyOfRange(0, 8).contentEquals(header))
        val plain = cipher(Cipher.DECRYPT_MODE, password, bytes.copyOfRange(8, 24), bytes.copyOfRange(24, 36))
            .doFinal(bytes, 36, bytes.size - 36)
        val type = object : com.google.gson.reflect.TypeToken<Map<String, KeyEntry>>() {}.type
        val parsed: Map<String, KeyEntry> = Gson().fromJson(plain.toString(Charsets.UTF_8), type)
        require(parsed.isNotEmpty())
        return parsed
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
        if (secret.length < 12) {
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

    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "В файл попадут: ${exportable.keys.joinToString(", ") { it.uppercase() }}. Придумайте пароль от 12 символов — без него файл не расшифровать.",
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
                    enabled = password.length >= 12 && password == repeat,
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
                    "Внимание: ключи (${exportable.keys.joinToString(", ") { it.uppercase() }}) будут сохранены В ОТКРЫТОМ ВИДЕ без шифрования!\n\nНе отправляйте файл в открытых чатах и удалите его после импорта клиентом. Для личного хранения используйте .skyobs-keys.",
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
