package com.skyguard.flight

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.Modifier
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.core.content.edit
import com.google.gson.Gson
import kotlinx.coroutines.*
import java.security.SecureRandom
import javax.crypto.*
import javax.crypto.spec.*

internal object JournalBackup {
    private val header = "SkyObs01".toByteArray()
    private const val limit = 16777216
    private fun cipher(mode:Int,password:String,salt:ByteArray,iv:ByteArray):Cipher {
        val spec = PBEKeySpec(password.toCharArray(),salt,600000,256)
        val key = try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded }
            finally { spec.clearPassword() }
        return Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode,SecretKeySpec(key,"AES"),GCMParameterSpec(128,iv))
            key.fill(0)
            updateAAD(header)
        }
    }
    internal data class InvalidRow(val line: Int, val reason: String)
    internal data class DetailedDecode(
        val valid: List<JournalLeg>,
        val invalid: List<InvalidRow>,
        val duplicatesSkipped: Int,
        val total: Int,
    )

    internal fun validateRowReason(row: JournalLeg): String? {
        if (row.day.isBlank() || runCatching { java.time.LocalDate.parse(row.day) }.isFailure) return "day"
        if (row.from.isBlank() || row.to.isBlank() || row.from == row.to) return "route"
        row.clock?.takeIf(String::isNotBlank)?.let {
            if (runCatching { java.time.LocalTime.parse(it) }.isFailure) return "clock"
        }
        row.arrivalClock?.takeIf(String::isNotBlank)?.let {
            if (runCatching { java.time.LocalTime.parse(it) }.isFailure) return "arrivalClock"
        }
        return null
    }

    fun encode(rows:List<JournalLeg>,password:String):ByteArray {
        require(password.length>=12 && rows.isNotEmpty())
        rows.forEach { require(validateRowReason(it) == null) }
        val random=SecureRandom()
        val salt=ByteArray(16).also(random::nextBytes)
        val iv=ByteArray(12).also(random::nextBytes)
        val bytes=Gson().toJson(rows).toByteArray()
        require(bytes.size+52<=limit)
        return header+salt+iv+cipher(Cipher.ENCRYPT_MODE,password,salt,iv).doFinal(bytes)
    }

    private fun decryptRawRows(bytes:ByteArray,password:String):List<JournalLeg> {
        require(bytes.size in 53..limit && bytes.copyOfRange(0,8).contentEquals(header))
        val data=cipher(Cipher.DECRYPT_MODE,password,bytes.copyOfRange(8,24),bytes.copyOfRange(24,36))
            .doFinal(bytes,36,bytes.size-36)
        val rows=Gson().fromJson(data.toString(Charsets.UTF_8),Array<JournalLeg>::class.java).toList()
        require(rows.isNotEmpty())
        return rows
    }

    internal fun decodeDetailed(bytes:ByteArray,password:String):DetailedDecode {
        val rows = decryptRawRows(bytes, password)
        val invalid = mutableListOf<InvalidRow>()
        val valid = mutableListOf<JournalLeg>()
        val seen = LinkedHashSet<JournalLeg>()
        var dups = 0
        rows.forEachIndexed { idx, row ->
            val reason = validateRowReason(row)
            if (reason != null) {
                invalid += InvalidRow(idx + 1, reason)
            } else if (!seen.add(row)) {
                dups++
            } else {
                valid += row
            }
        }
        return DetailedDecode(valid = valid, invalid = invalid, duplicatesSkipped = dups, total = rows.size)
    }

    fun decode(bytes:ByteArray,password:String):List<JournalLeg> {
        val rows = decryptRawRows(bytes, password)
        require(rows.distinct().size==rows.size)
        rows.forEach { require(validateRowReason(it) == null) }
        return rows
    }
}

/** Gson can leave required fields empty, and such a row would break the whole logbook screen. */
@Suppress("SENSELESS_COMPARISON")
internal fun readJournalLeg(json: String, gson: Gson): JournalLeg? =
    runCatching { gson.fromJson(json, JournalLeg::class.java) }.getOrNull()
        ?.takeIf { it.day != null && it.from != null && it.to != null }

internal fun loadStoredJournal(context: android.content.Context): List<JournalLeg> {
    val prefs = context.getSharedPreferences("skyguard_prefs", 0).takeIf { it.contains("journal") }
        ?: context.getSharedPreferences("skyobs.personal", 0)
    val gson = Gson()
    val damaged = mutableListOf<String>()
    val rows = prefs.getStringSet("journal", emptySet()).orEmpty().mapNotNull { json ->
        readJournalLeg(json, gson).also { if (it == null) damaged += json }
    }
    DamagedRecords.keep(prefs, "journal", damaged)
    return rows.sortedByDescending { it.day }
}

internal fun saveStoredJournal(context: android.content.Context, rows: List<JournalLeg>) {
    val prefs = context.getSharedPreferences("skyguard_prefs", 0).takeIf { it.contains("journal") }
        ?: context.getSharedPreferences("skyobs.personal", 0)
    val gson = Gson()
    prefs.edit {
        putStringSet("journal", rows.map { gson.toJson(it) }.toSet())
    }
}

@Composable
internal fun JournalBackupPanel(rows:List<JournalLeg>,blocked:Boolean,report:(String)->Unit,restore:(List<JournalLeg>)->Unit) {
    val context=LocalContext.current
    val resolver=context.contentResolver
    val scope=rememberCoroutineScope()
    var writing by remember { mutableStateOf<Boolean?>(null) }
    var password by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }
    var working by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<JournalBackup.DetailedDecode?>(null) }
    fun reset(){ writing=null; password=""; repeat="" }
    fun process(uri:android.net.Uri?,save:Boolean) {
        val secret=password
        reset()
        if(uri==null) { report(tr("Выбор файла отменён. Журнал сохранён без изменений.", "File selection canceled. The logbook has not changed.")); return }
        if(secret.isEmpty()) { report(tr("Откройте копию заново и повторите ввод пароля.", "Open the backup again and re-enter the password.")); return }
        working=true
        scope.launch {
            try {
                val decoded = withContext(Dispatchers.IO) {
                    if(save) {
                        val data=JournalBackup.encode(rows,secret)
                        requireNotNull(resolver.openOutputStream(uri,"wt")).use { it.write(data) }
                        null
                    } else {
                        val data=requireNotNull(resolver.openInputStream(uri)).use { it.readUpTo(16777217) }
                        JournalBackup.decodeDetailed(data,secret)
                    }
                }
                if (decoded != null) {
                    if (decoded.valid.isEmpty()) {
                        val badLines = decoded.invalid.take(8).joinToString(", ") { "#${it.line}" } + if (decoded.invalid.size > 8) "…" else ""
                        report(String.format(tr("В файле .skyobs найдены некорректные строки (%1\$s). Импорт отменён, исходный файл не изменён.", "Invalid rows were found in the .skyobs file (%1\$s). Import cancelled; the original file was not modified."), badLines))
                    } else {
                        pending = decoded
                    }
                }
                if(save) BackupReminder.markSaved(context, BackupKind.JOURNAL)
                if(save) report(tr("Зашифрованная копия сохранена", "Encrypted backup saved"))
            } catch(e:CancellationException){throw e}
            catch(_:Exception){ report(if(save) tr("Не удалось записать копию", "Couldn't save the backup") else tr("Проверьте пароль и файл копии", "Check the password and the backup file")) }
            finally {working=false}
        }
    }
    val output=rememberLauncherForActivityResult(CreateDocument("application/octet-stream")) { process(it,true) }
    val input=rememberLauncherForActivityResult(OpenDocument()) { process(it,false) }
    TextButton(enabled=!blocked && !working && rows.isNotEmpty(),onClick={writing=true}, shape = MaterialTheme.shapes.small) {Text(tr("Зашифрованная копия", "Encrypted backup"))}
    TextButton(enabled=!blocked && !working,onClick={writing=false}, shape = MaterialTheme.shapes.small) {Text(if(working) tr("Обработка…", "Working…") else tr("Восстановить копию", "Restore backup"))}
    writing?.let { save ->
        AlertDialog(onDismissRequest={reset()},title={Text(if(save) tr("Копия журнала", "Logbook backup") else tr("Открыть копию", "Open backup"))},text={
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(tr("Только журнал и привязки. Пароль от 12 символов. Восстановить пароль нельзя.", "Logbook and airport links only. Password of 12 characters or more. The password can't be recovered."))
                OutlinedTextField(password,{password=it.take(256)},label={Text(tr("Пароль", "Password"))},singleLine=true,visualTransformation=PasswordVisualTransformation())
                if(save) OutlinedTextField(repeat,{repeat=it.take(256)},label={Text(tr("Повторите пароль", "Repeat the password"))},singleLine=true,visualTransformation=PasswordVisualTransformation())
            }
        },confirmButton={TextButton(enabled=password.length>=12 && (!save || repeat==password),onClick={
            if(save) output.launch("SkyObs-journal.skyobs") else input.launch(arrayOf("*/*"))
        }, shape = MaterialTheme.shapes.small) {Text(tr("Выбрать файл", "Choose file"))}},dismissButton={TextButton(onClick={reset()}, shape = MaterialTheme.shapes.small){Text(tr("Отмена", "Cancel"))}})
    }
    pending?.let { decoded ->
        val next = decoded.valid
        val invalidNote = if (decoded.invalid.isNotEmpty()) {
            val badLines = decoded.invalid.take(8).joinToString(", ") { "#${it.line}" } + if (decoded.invalid.size > 8) "…" else ""
            "\n\n" + String.format(
                tr("В файле .skyobs найдены некорректные строки (%1\$s) с неверной датой, временем или маршрутом.\n\nПропустить их и продолжить с остальными (%2\$d)? Исходный файл не изменится.", "Invalid rows (%1\$s) with a bad date, time, or route were found in the .skyobs file.\n\nSkip them and continue with the remaining %2\$d rows? The original file will not be modified."),
                badLines,
                next.size,
            )
        } else ""
        AlertDialog(onDismissRequest={pending=null},title={Text(tr("Заменить журнал?", "Replace the logbook?"))},
            text={Text(tr("Сейчас записей · ", "Entries now · ")+rows.size+tr(". В копии · ", ". In the backup · ")+next.size+tr(". Планы · ", ". Plans · ")+rows.count { it.planned==true }+" → "+next.count { it.planned==true }+tr(". Отслеживание планов обновится.", ". Tracking of plans will be updated.")+invalidNote)},
            confirmButton={TextButton(enabled=!blocked,onClick={pending=null;restore(next)}, shape = MaterialTheme.shapes.small){Text(tr("Заменить", "Replace"))}},
            dismissButton={TextButton(onClick={pending=null}, shape = MaterialTheme.shapes.small){Text(tr("Отмена", "Cancel"))}})
    }
}
