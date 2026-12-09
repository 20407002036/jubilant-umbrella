package com.financialassistant.tracking

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import com.financialassistant.security.EncryptionManager
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Remembers outgoing transactions that were auto-captured but still need the user
 * to confirm what they were for. Backed by encrypted prefs so it survives process
 * death and is cleared once the purpose is saved.
 */
@Singleton
class PendingPurposeStore @Inject constructor(
    @ApplicationContext context: Context
) {
    private val prefs = EncryptionManager.getEncryptedSharedPreferences(context)

    fun add(receiptNumber: String) {
        if (receiptNumber.isBlank()) return
        val current = pending().toMutableSet()
        current.add(receiptNumber)
        prefs.edit().putStringSet(KEY_PENDING, current).apply()
    }

    fun remove(receiptNumber: String) {
        if (receiptNumber.isBlank()) return
        val current = pending().toMutableSet()
        if (current.remove(receiptNumber)) {
            prefs.edit().putStringSet(KEY_PENDING, current).apply()
        }
    }

    fun pending(): Set<String> =
        prefs.getStringSet(KEY_PENDING, emptySet()).orEmpty().toSet()

    fun peek(): String? = pending().firstOrNull()

    private companion object {
        const val KEY_PENDING = "pending_purpose_receipts"
    }
}
