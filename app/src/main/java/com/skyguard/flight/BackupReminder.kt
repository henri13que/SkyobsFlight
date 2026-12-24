package com.skyguard.flight

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.TimeUnit

/** Google backup is off on purpose, so files saved by hand are the only copies of these data. */
internal enum class BackupKind {
    FLIGHTS, WALLET, JOURNAL, KEYS;

    val title: String get() = when (this) {
        FLIGHTS -> tr("рейсы и талоны", "flights and passes")
        WALLET -> tr("кошелёк и багаж", "wallet and baggage")
        JOURNAL -> tr("журнал", "logbook")
        KEYS -> tr("ключи", "keys")
    }
}

internal object BackupReminder {
    private const val PREFS = "skyobs_backup_log"
    private const val SNOOZE = "snoozed_until"
    /** One or two flights are quick to add again and are not worth a reminder. */
    private const val MIN_FLIGHTS = 3
    val MAX_AGE = TimeUnit.DAYS.toMillis(30)
    val SNOOZE_FOR = TimeUnit.DAYS.toMillis(14)

    private val revision = MutableStateFlow(0)
    val changes: StateFlow<Int> = revision.asStateFlow()

    fun present(flights: Int, passes: Int, wallet: Int, journal: Int, hasKeys: Boolean): Set<BackupKind> = buildSet {
        if (flights >= MIN_FLIGHTS || passes > 0) add(BackupKind.FLIGHTS)
        if (wallet > 0) add(BackupKind.WALLET)
        if (journal > 0) add(BackupKind.JOURNAL)
        if (hasKeys) add(BackupKind.KEYS)
    }

    /** The full JSON backup also holds the wallet. Keys rarely change, so one copy of them is enough. */
    fun missing(present: Set<BackupKind>, saved: Map<BackupKind, Long>, now: Long): List<BackupKind> =
        BackupKind.entries.filter { kind ->
            if (kind !in present) return@filter false
            val at = when (kind) {
                BackupKind.WALLET -> maxOf(saved[kind] ?: 0L, saved[BackupKind.FLIGHTS] ?: 0L)
                else -> saved[kind] ?: 0L
            }
            at <= 0L || (kind != BackupKind.KEYS && now - at >= MAX_AGE)
        }

    /** Missing keys are named in the reminder but never cause one alone. */
    fun due(missing: List<BackupKind>, snoozedUntil: Long, now: Long): Boolean =
        now >= snoozedUntil && missing.any { it != BackupKind.KEYS }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun saved(context: Context): Map<BackupKind, Long> =
        BackupKind.entries.associateWith { prefs(context).getLong(it.name, 0L) }.filterValues { it > 0L }

    fun snoozedUntil(context: Context): Long = prefs(context).getLong(SNOOZE, 0L)

    fun markSaved(context: Context, kind: BackupKind) {
        prefs(context).edit { putLong(kind.name, System.currentTimeMillis()) }
        revision.value++
    }

    fun snooze(context: Context) {
        prefs(context).edit { putLong(SNOOZE, System.currentTimeMillis() + SNOOZE_FOR) }
        revision.value++
    }

    fun missing(context: Context, repo: SkyGuardRepository): List<BackupKind> = missing(
        present(
            flights = repo.getSavedFlights().size + repo.getArchivedFlights().size,
            passes = repo.getSavedBoardingPasses().size,
            wallet = BaggageStore.loadAll(context).size + TravelWalletStore.load(context).size + repo.getProfileLoungeCodes().size,
            journal = loadStoredJournal(context).size,
            hasKeys = ApiKeysBackup.exportMap(repo.storedKeys).isNotEmpty(),
        ),
        saved(context), System.currentTimeMillis(),
    )
}
