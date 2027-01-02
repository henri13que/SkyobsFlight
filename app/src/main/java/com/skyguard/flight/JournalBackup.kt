package com.skyguard.flight

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.Modifier
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.core.content.edit
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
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
    internal data class FieldConflict(val line: Int, val field: String)
    internal data class DetailedDecode(
        val valid: List<JournalLeg>,
        val invalid: List<InvalidRow>,
        val duplicatesSkipped: Int,
        val total: Int,
        val fieldConflicts: List<FieldConflict> = emptyList(),
        val disputedCount: Int = 0,
    )

    private val gson = Gson()

    private fun JsonObject.optBoolean(name: String): Boolean? =
        get(name)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean }?.asBoolean

    private fun JsonObject.optTrimmedString(name: String): String? =
        get(name)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString?.trim()

    private fun hasInvalidRawMinutes(obj: JsonObject): Boolean {
        val el = obj.get("minutes") ?: return false
        if (el.isJsonNull) return false
        if (!el.isJsonPrimitive || !el.asJsonPrimitive.isNumber) return true
        val num = runCatching { el.asDouble }.getOrNull() ?: return true
        if (!num.isFinite() || num != kotlin.math.floor(num)) return true
        val n = num.toLong()
        return n < 0L || n > 1440L
    }

    internal fun classifyDecodeError(error: Throwable): String = when {
        error is javax.crypto.AEADBadTagException || error is javax.crypto.BadPaddingException -> "password"
        error is com.google.gson.JsonParseException || error is IllegalStateException -> "data"
        else -> "format"
    }

    /**
     * Parses a JSON object representing either Android (planned/arrivalClock), Web (future/landing),
     * or mixed .skyobs row into a canonical JournalLeg while reporting field-level conflicts.
     */
    internal fun parseCompatLeg(
        obj: JsonObject,
        line: Int = 0,
        conflictsOut: MutableList<FieldConflict>? = null,
    ): JournalLeg? {
        val rawLeg = runCatching { gson.fromJson(obj, JournalLeg::class.java) }.getOrNull() ?: return null
        @Suppress("SENSELESS_COMPARISON")
        if (rawLeg.day == null || rawLeg.from == null || rawLeg.to == null) return null

        val planned = obj.optBoolean("planned")
        val future = obj.optBoolean("future")
        if (planned != null && future != null && planned != future) {
            conflictsOut?.add(FieldConflict(line, "planned_future"))
        }
        val resolvedPlanned = planned ?: future

        val arrClock = obj.optTrimmedString("arrivalClock")?.takeIf(String::isNotEmpty)
        val landing = obj.optTrimmedString("landing")?.takeIf(String::isNotEmpty)
        if (arrClock != null && landing != null && arrClock != landing) {
            conflictsOut?.add(FieldConflict(line, "arrival_clock"))
        }
        val resolvedArrivalClock = arrClock ?: landing
        val cleanClock = rawLeg.clock?.trim()?.takeIf(String::isNotEmpty)
        val cleanMinutes = if (hasInvalidRawMinutes(obj)) null else rawLeg.minutes?.takeIf { it in 1..1440 }

        @Suppress("USELESS_ELVIS")
        val safeNumber = (rawLeg.number ?: "").trim()
        return rawLeg.copy(
            day = rawLeg.day.trim(),
            from = rawLeg.from.trim(),
            to = rawLeg.to.trim(),
            number = safeNumber,
            clock = cleanClock,
            minutes = cleanMinutes,
            planned = resolvedPlanned,
            arrivalClock = resolvedArrivalClock,
        )
    }

    private fun encodeWireArray(rows: List<JournalLeg>): ByteArray {
        val arr = JsonArray()
        for (row in rows) {
            val obj = gson.toJsonTree(row).asJsonObject
            // Mirror Web-compatible aliases alongside canonical Android fields so both platforms read seamlessly.
            row.planned?.let { obj.addProperty("future", it) }
            row.arrivalClock?.takeIf(String::isNotBlank)?.let { obj.addProperty("landing", it) }
            arr.add(obj)
        }
        return gson.toJson(arr).toByteArray(Charsets.UTF_8)
    }

    internal fun validateRowReason(row: JournalLeg): String? {
        if (row.day.isBlank() || runCatching { java.time.LocalDate.parse(row.day) }.isFailure) return "day"
        if (row.from.isBlank() || row.to.isBlank() || row.from == row.to) return "route"
        row.clock?.takeIf(String::isNotBlank)?.let {
            if (runCatching { java.time.LocalTime.parse(it) }.isFailure) return "clock"
        }
        row.arrivalClock?.takeIf(String::isNotBlank)?.let {
            if (runCatching { java.time.LocalTime.parse(it) }.isFailure) return "arrivalClock"
        }
        row.minutes?.let {
            if (it < 0 || it > 1440) return "minutes"
        }
        return null
    }

    fun encode(rows:List<JournalLeg>,password:String):ByteArray {
        require(password.length>=12 && rows.isNotEmpty())
        rows.forEach { require(validateRowReason(it) == null) }
        val random=SecureRandom()
        val salt=ByteArray(16).also(random::nextBytes)
        val iv=ByteArray(12).also(random::nextBytes)
        val bytes=encodeWireArray(rows)
        require(bytes.size+52<=limit)
        return header+salt+iv+cipher(Cipher.ENCRYPT_MODE,password,salt,iv).doFinal(bytes)
    }

    private fun decryptRawObjects(bytes:ByteArray,password:String):List<JsonElement> {
        require(bytes.size in 53..limit && bytes.copyOfRange(0,8).contentEquals(header))
        val data=cipher(Cipher.DECRYPT_MODE,password,bytes.copyOfRange(8,24),bytes.copyOfRange(24,36))
            .doFinal(bytes,36,bytes.size-36)
        val parsed = JsonParser.parseString(data.toString(Charsets.UTF_8))
        check(parsed.isJsonArray && parsed.asJsonArray.size() > 0) { "empty_or_corrupt_journal" }
        return parsed.asJsonArray.toList()
    }

    internal fun decodeDetailed(bytes:ByteArray,password:String):DetailedDecode {
        val rawObjects = decryptRawObjects(bytes, password)
        val invalid = mutableListOf<InvalidRow>()
        val conflicts = mutableListOf<FieldConflict>()
        val parsedValid = mutableListOf<JournalLeg>()
        rawObjects.forEachIndexed { idx, el ->
            val line = idx + 1
            if (!el.isJsonObject) {
                invalid += InvalidRow(line, "format")
                return@forEachIndexed
            }
            val obj = el.asJsonObject
            // Validate both arrivalClock and landing BEFORE merging aliases so invalid landing (e.g. 99:99) is caught.
            val rawLanding = obj.optTrimmedString("landing")?.takeIf(String::isNotEmpty)
            if (rawLanding != null && runCatching { java.time.LocalTime.parse(rawLanding) }.isFailure) {
                invalid += InvalidRow(line, "landing")
                return@forEachIndexed
            }
            if (hasInvalidRawMinutes(obj)) {
                invalid += InvalidRow(line, "minutes")
                return@forEachIndexed
            }
            val row = parseCompatLeg(obj, line, conflicts)
            if (row == null) {
                invalid += InvalidRow(line, "format")
                return@forEachIndexed
            }
            val reason = validateRowReason(row)
            if (reason != null) {
                invalid += InvalidRow(line, reason)
            } else {
                parsedValid += row
            }
        }
        val deduped = dedupeJournalImport(emptyList(), parsedValid)
        return DetailedDecode(
            valid = deduped.added,
            invalid = invalid,
            duplicatesSkipped = deduped.duplicatesInBatch,
            total = rawObjects.size,
            fieldConflicts = conflicts,
            disputedCount = deduped.disputed.size,
        )
    }

    fun decode(bytes:ByteArray,password:String):List<JournalLeg> {
        val rawObjects = decryptRawObjects(bytes, password)
        val rows = rawObjects.mapIndexed { idx, el ->
            require(el.isJsonObject)
            val obj = el.asJsonObject
            val rawLanding = obj.optTrimmedString("landing")?.takeIf(String::isNotEmpty)
            if (rawLanding != null) require(runCatching { java.time.LocalTime.parse(rawLanding) }.isSuccess)
            require(!hasInvalidRawMinutes(obj))
            val leg = requireNotNull(parseCompatLeg(obj, idx + 1))
            require(validateRowReason(leg) == null)
            leg
        }
        require(rows.distinct().size==rows.size)
        return rows
    }
}

/** Gson can leave required fields empty, and legacy Web rows may store future/landing instead of planned/arrivalClock. */
@Suppress("SENSELESS_COMPARISON")
internal fun readJournalLeg(json: String, gson: Gson): JournalLeg? =
    runCatching { JsonParser.parseString(json) }.getOrNull()
        ?.takeIf { it.isJsonObject }
        ?.let { JournalBackup.parseCompatLeg(it.asJsonObject) }

internal fun loadStoredJournal(context: android.content.Context): List<JournalLeg> {
    val prefs = context.getSharedPreferences("skyguard_prefs", 0).takeIf { it.contains("journal") }
        ?: context.getSharedPreferences("skyobs.personal", 0)
    val gson = Gson()
    val damaged = mutableListOf<String>()
    val rawSet = prefs.getStringSet("journal", emptySet()).orEmpty()
    val rows = rawSet.mapNotNull { json ->
        readJournalLeg(json, gson).also { if (it == null) damaged += json }
    }
    DamagedRecords.keep(prefs, "journal", damaged, rawOriginal = if (damaged.isNotEmpty()) rawSet.joinToString(prefix = "[", postfix = "]") else null)
    return rows.sortedByDescending { it.day }
}

internal fun saveStoredJournal(context: android.content.Context, rows: List<JournalLeg>) {
    val prefs = context.getSharedPreferences("skyguard_prefs", 0).takeIf { it.contains("journal") }
        ?: context.getSharedPreferences("skyobs.personal", 0)
    val gson = Gson()
    val rawSet = prefs.getStringSet("journal", emptySet()).orEmpty()
    val damaged = rawSet.filter { readJournalLeg(it, gson) == null }
    if (damaged.isNotEmpty() && !DamagedRecords.keep(prefs, "journal", damaged, rawOriginal = rawSet.joinToString(prefix = "[", postfix = "]")).kept) {
        return
    }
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
            catch(e:Exception){
                report(
                    if(save) tr("Не удалось записать копию", "Couldn't save the backup")
                    else when (JournalBackup.classifyDecodeError(e)) {
                        "password" -> tr("Неверный пароль или повреждённый зашифрованный файл .skyobs.", "Wrong password or corrupted encrypted .skyobs file.")
                        "data" -> tr("Файл .skyobs расшифрован, но содержит повреждённые или пустые данные журнала.", "The .skyobs file was decrypted, but its logbook data is corrupted or empty.")
                        else -> tr("Файл не похож на резервную копию SkyObs (.skyobs).", "This file does not look like a SkyObs backup (.skyobs).")
                    }
                )
            }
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
        val merged = remember(rows, next) { dedupeJournalImport(rows, next) }
        val totalDisputed = decoded.disputedCount + merged.disputed.size
        val invalidNote = if (decoded.invalid.isNotEmpty()) {
            val badLines = decoded.invalid.take(8).joinToString(", ") { "#${it.line}" } + if (decoded.invalid.size > 8) "…" else ""
            "\n\n" + String.format(
                tr("В файле .skyobs найдены некорректные строки (%1\$s) с неверной датой, временем или маршрутом.\n\nПропустить их и продолжить с остальными (%2\$d)? Исходный файл не изменится.", "Invalid rows (%1\$s) with a bad date, time, or route were found in the .skyobs file.\n\nSkip them and continue with the remaining %2\$d rows? The original file will not be modified."),
                badLines,
                next.size,
            )
        } else ""
        val conflictNote = if (decoded.fieldConflicts.isNotEmpty()) {
            "\n\n" + String.format(
                tr("Смешанных записей со спором полей: %1\$d (приоритет у planned/arrivalClock).", "Mixed records with conflicting fields: %1\$d (planned/arrivalClock kept)."),
                decoded.fieldConflicts.size,
            )
        } else ""
        val disputedNote = if (totalDisputed > 0) {
            "\n\n" + String.format(
                tr("Пропущено спорных совпадений (разные номера или время): %1\$d.", "Disputed matches skipped (different flight numbers or times): %1\$d."),
                totalDisputed,
            )
        } else ""
        AlertDialog(onDismissRequest={pending=null},title={Text(tr("Восстановить копию", "Restore backup"))},
            text={Text(tr("Сейчас записей · ", "Entries now · ")+rows.size+tr(". В копии · ", ". In the backup · ")+next.size+tr(". Планы · ", ". Plans · ")+rows.count { it.planned==true }+" → "+next.count { it.planned==true }+tr(". Отслеживание планов обновится.", ". Tracking of plans will be updated.")+conflictNote+disputedNote+invalidNote)},
            confirmButton={
                Row {
                    if (rows.isNotEmpty() && merged.added.isNotEmpty()) {
                        TextButton(enabled=!blocked,onClick={pending=null;restore(rows + merged.added)}, shape = MaterialTheme.shapes.small){
                            Text(tr("Объединить", "Merge") + " (+${merged.added.size})")
                        }
                    }
                    TextButton(enabled=!blocked,onClick={pending=null;restore(next)}, shape = MaterialTheme.shapes.small){Text(tr("Заменить", "Replace"))}
                }
            },
            dismissButton={TextButton(onClick={pending=null}, shape = MaterialTheme.shapes.small){Text(tr("Отмена", "Cancel"))}})
    }
}
