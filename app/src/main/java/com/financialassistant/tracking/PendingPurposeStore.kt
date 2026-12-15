package com.financialassistant.tracking

import android.content.Context
import com.financialassistant.security.EncryptionManager
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Queue of outgoing transactions captured *after* this feature was installed that
 * still need the user to confirm what they were for. Backed by encrypted prefs so
 * it survives process death, and exposed as a Flow so the UI reacts immediately.
 *
 * Historical transactions are never added here: they are not a prompt-worthy nag.
 * A skipped receipt is remembered so a re-import can't resurrect the prompt.
 */
@Singleton
class PendingPurposeStore @Inject constructor(
    @ApplicationContext context: Context
) {
    private val prefs = EncryptionManager.getEncryptedSharedPreferences(context)

    private val _pending = MutableStateFlow(read(KEY_PENDING))
    val pendingFlow: StateFlow<Set<String>> = _pending.asStateFlow()

    fun add(receiptNumber: String) {
        if (receiptNumber.isBlank() || isSkipped(receiptNumber)) return
        val updated = pending() + receiptNumber
        write(KEY_PENDING, updated)
        _pending.value = updated
    }

    fun remove(receiptNumber: String) {
        if (receiptNumber.isBlank()) return
        val updated = pending() - receiptNumber
        if (updated.size != _pending.value.size) {
            write(KEY_PENDING, updated)
            _pending.value = updated
        }
    }

    /** Dismiss a prompt permanently: keep the transaction unlabeled and don't nag again. */
    fun skip(receiptNumber: String) {
        if (receiptNumber.isBlank()) return
        val skipped = read(KEY_SKIPPED) + receiptNumber
        write(KEY_SKIPPED, skipped)
        remove(receiptNumber)
    }

    fun isSkipped(receiptNumber: String): Boolean =
        receiptNumber in read(KEY_SKIPPED)

    fun pending(): Set<String> = read(KEY_PENDING)

    fun peek(): String? = pending().firstOrNull()

    private fun read(key: String): Set<String> =
        prefs.getStringSet(key, emptySet()).orEmpty().toSet()

    private fun write(key: String, value: Set<String>) {
        prefs.edit().putStringSet(key, value).apply()
    }

    private companion object {
        const val KEY_PENDING = "pending_purpose_receipts"
        const val KEY_SKIPPED = "skipped_purpose_receipts"
    }
}
