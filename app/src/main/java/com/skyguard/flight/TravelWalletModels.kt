package com.skyguard.flight

import android.content.Context
import androidx.annotation.Keep
import androidx.annotation.StringRes
import androidx.core.content.edit
import com.google.gson.Gson
import java.util.UUID

@Keep
enum class TravelWalletKind(
    @param:StringRes val labelRes: Int,
    @param:StringRes val hintRes: Int,
) {
    LOYALTY(R.string.tw_kind_loyalty, R.string.tw_hint_loyalty),
    TRANSIT(R.string.tw_kind_transit, R.string.tw_hint_transit),
    INSURANCE(R.string.tw_kind_insurance, R.string.tw_hint_insurance),
    STAY(R.string.tw_kind_stay, R.string.tw_hint_stay),
    ENTRY_DOC(R.string.tw_kind_entry, R.string.tw_hint_entry),
    ESIM(R.string.tw_kind_esim, R.string.tw_hint_esim),
}

/**
 * Local-only travel wallet card (no payment/bank cards, no passport numbers).
 */
@Keep
data class TravelWalletItem(
    val id: String = UUID.randomUUID().toString(),
    val kind: TravelWalletKind = TravelWalletKind.LOYALTY,
    val title: String = "",
    val subtitle: String? = null,
    val code: String? = null,
    val validUntil: String? = null,
    val phone: String? = null,
    val notes: String? = null,
    val qrPayload: String? = null,
    val addedAt: Long = System.currentTimeMillis(),
)

object TravelWalletStore {
    private const val PREFS_NAME = "skyobs_travel_wallet_v1"
    private const val KEY_ITEMS = "items_json"
    private val gson = Gson()

    fun load(context: Context): List<TravelWalletItem> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_ITEMS, null) ?: return emptyList()
        val stored = decodeStored(raw, TravelWalletItem::class.java, gson) { item ->
            item.takeIf { it.id.isNotBlank() && it.title.isNotBlank() }
        }
        DamagedRecords.keep(prefs, "travel_wallet", stored.damaged, rawOriginal = raw)
        return stored.rows.sortedByDescending { it.addedAt }
    }

    fun save(context: Context, item: TravelWalletItem): List<TravelWalletItem> {
        val clean = sanitize(item) ?: return load(context)
        val updated = (load(context).filterNot { it.id == clean.id } + clean)
            .sortedByDescending { it.addedAt }
        persist(context, updated)
        return updated
    }

    fun replaceAll(context: Context, items: List<TravelWalletItem>) {
        persist(context, items.mapNotNull(::sanitize).sortedByDescending { it.addedAt })
    }

    fun sanitize(item: TravelWalletItem): TravelWalletItem? {
        val title = item.title.trim().take(80)
        if (item.id.isBlank() || title.isBlank()) return null
        return item.copy(
            title = title,
            subtitle = item.subtitle?.trim()?.take(120)?.takeIf(String::isNotBlank),
            code = item.code?.trim()?.take(64)?.takeIf(String::isNotBlank),
            validUntil = item.validUntil?.trim()?.take(48)?.takeIf(String::isNotBlank),
            phone = item.phone?.trim()?.take(32)?.takeIf(String::isNotBlank),
            notes = item.notes?.trim()?.take(240)?.takeIf(String::isNotBlank),
            qrPayload = item.qrPayload?.trim()?.take(512)?.takeIf(String::isNotBlank),
        )
    }

    fun delete(context: Context, id: String): List<TravelWalletItem> {
        val updated = load(context).filterNot { it.id == id }
        persist(context, updated)
        return updated
    }

    private fun persist(context: Context, items: List<TravelWalletItem>) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_ITEMS, null)
        if (raw != null) {
            val stored = decodeStored(raw, TravelWalletItem::class.java, gson) { item ->
                item.takeIf { it.id.isNotBlank() && it.title.isNotBlank() }
            }
            if (!DamagedRecords.keep(prefs, "travel_wallet", stored.damaged, rawOriginal = raw).kept) {
                return
            }
        }
        prefs.edit {
            putString(KEY_ITEMS, gson.toJson(items))
        }
    }
}
