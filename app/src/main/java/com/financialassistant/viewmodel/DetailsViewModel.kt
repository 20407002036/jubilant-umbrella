package com.financialassistant.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.financialassistant.data.entities.TransactionEntity
import com.financialassistant.data.repository.TransactionRepository
import com.financialassistant.sync.GoogleSheetSyncPreferences
import com.financialassistant.sync.SheetSyncScheduler
import com.financialassistant.sync.TrackedOutflowFilter
import com.financialassistant.tracking.PendingPurposeStore
import com.financialassistant.tracking.PurposePromptNotifier
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class DetailsViewModel @Inject constructor(
    private val repository: TransactionRepository,
    private val sheetSyncScheduler: SheetSyncScheduler,
    private val preferences: GoogleSheetSyncPreferences,
    private val pendingPurposeStore: PendingPurposeStore,
    private val purposePromptNotifier: PurposePromptNotifier
) : ViewModel() {

    private val _receiptNumber = MutableStateFlow("")
    private val _note = MutableStateFlow("")
    private val _message = MutableStateFlow<String?>(null)
    private val _busy = MutableStateFlow(false)

    /** Editable purpose ("what was this for?"). Sent to the MoneyOut tab on save. */
    val note: StateFlow<String> = _note.asStateFlow()
    val message: StateFlow<String?> = _message.asStateFlow()
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    val transaction: StateFlow<TransactionEntity?> = _receiptNumber.flatMapLatest { receipt ->
        transactionFlow(receipt)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = null
    )

    /** Called from the screen so the same ViewModel can be reused across navigations. */
    fun load(receiptNumber: String) {
        if (_receiptNumber.value == receiptNumber) return
        _receiptNumber.value = receiptNumber
        _message.value = null
        viewModelScope.launch {
            _note.value = repository.getTransactionByReceipt(receiptNumber)?.note.orEmpty()
        }
    }

    fun onNoteChanged(value: String) {
        _note.value = value
        _message.value = null
    }

    fun applySuggestion(suggestion: String) {
        _note.value = suggestion
        _message.value = null
    }

    /** Dismiss the prompt without labeling; the transaction stays uncategorized. */
    fun skip() {
        val receipt = _receiptNumber.value
        if (receipt.isBlank()) return
        pendingPurposeStore.skip(receipt)
        purposePromptNotifier.dismiss(receipt)
        _message.value = "Skipped. This transaction stays uncategorized and won't prompt again."
    }

    /** Saves the purpose locally and, for outgoing money, refreshes the sheet row. */
    fun saveNote() {
        val transaction = transaction.value ?: return
        val receipt = transaction.receiptNumber
        val trimmed = _note.value.trim()
        val isOutgoing = TrackedOutflowFilter.isOutgoing(transaction.type)

        if (trimmed.isBlank()) {
            _message.value = if (isOutgoing) "Add a purpose before saving." else "Note cleared."
            if (!isOutgoing) {
                viewModelScope.launch { repository.updateTransactionNote(receipt, "") }
            }
            return
        }

        viewModelScope.launch {
            _busy.value = true
            repository.updateTransactionNote(receipt, trimmed)
            pendingPurposeStore.remove(receipt)
            purposePromptNotifier.dismiss(receipt)

            // Align category for accurate spending charts.
            val category = normalizeCategory(trimmed)
            if (category != null) {
                repository.updateTransactionCategory(receipt, category)
            }

            if (transaction.type == "RECEIVED") {
                _message.value = "Note saved on this device."
            } else {
                // Force a fresh write so an already-synced row is updated, not duplicated.
                repository.resetTransactionSynced(receipt)
                if (preferences.isOutConfigured() && isOutgoing) {
                    sheetSyncScheduler.enqueue(receipt)
                    _message.value = "Purpose saved. The MoneyOut row will be updated in the sheet."
                } else {
                    _message.value = "Purpose saved on this device. Enable money-out sync in Settings to send it."
                }
            }
            _busy.value = false
        }
    }

    fun suggestionsFor(transaction: TransactionEntity): List<String> {
        if (transaction.type == "RECEIVED") return emptyList()
        val merchant = transaction.recipient.lowercase()
        val suggested = linkedSetOf<String>()

        // Category from auto-categorization is the strongest signal.
        val category = transaction.category.trim()
        if (category.isNotBlank() && !category.equals("Uncategorized", true)) {
            suggested += category
        }

        // Merchant-based hints.
        when {
            listOf("uber", "bolt", "taxi", "matatu", "transport").any { it in merchant } ->
                suggested += "Transport"
            listOf("naivas", "carrefour", "supermarket", "shop", "mart").any { it in merchant } ->
                suggested += "Groceries"
            listOf("java", "restaurant", "cafe", "food", "kfc", "chicken", "pizza").any { it in merchant } ->
                suggested += "Food"
            listOf("kplc", "token", "power", "water", "rent", "utility").any { it in merchant } ->
                suggested += "Utilities"
            listOf("safaricom", "airtel", "telkom", "airtime", "data", "bundle").any { it in merchant } ->
                suggested += "Airtime/Data"
            listOf("salary", "wage").any { it in merchant } -> suggested += "Salary"
            listOf("school", "fee", "tuition").any { it in merchant } -> suggested += "School fees"
            listOf("hospital", "clinic", "pharmacy", "chem").any { it in merchant } ->
                suggested += "Health"
        }

        // Common quick picks.
        suggested += listOf("Groceries", "Transport", "Food", "Utilities", "Rent", "Airtime/Data", "Shopping", "Family support")
        return suggested.take(6).toList()
    }

    /** Manually (re)sends this transaction to its configured sheet destination. */
    fun syncNow() {
        val transaction = transaction.value ?: return
        val configured = if (transaction.type == "RECEIVED") {
            preferences.isConfigured()
        } else {
            preferences.isOutConfigured() && TrackedOutflowFilter.isOutgoing(transaction.type)
        }
        if (!configured) {
            _message.value = "Configure and enable sync in Settings first."
            return
        }
        viewModelScope.launch {
            repository.resetTransactionSynced(transaction.receiptNumber)
            sheetSyncScheduler.enqueue(transaction.receiptNumber)
            _message.value = "Queued for sync to the sheet."
        }
    }

    fun delete(onDeleted: () -> Unit) {
        val transaction = transaction.value ?: return
        viewModelScope.launch {
            pendingPurposeStore.remove(transaction.receiptNumber)
            purposePromptNotifier.dismiss(transaction.receiptNumber)
            repository.deleteTransaction(transaction)
            onDeleted()
        }
    }

    private fun transactionFlow(receipt: String): Flow<TransactionEntity?> {
        if (receipt.isBlank()) return flowOf(null)
        return repository.getAllTransactions().map { list ->
            list.firstOrNull { it.receiptNumber == receipt }
        }
    }

    private fun normalizeCategory(purpose: String): String? {
        val p = purpose.trim()
        return when {
            p.equals("Airtime/Data", true) || p.equals("Airtime", true) || p.equals("Data", true) -> "Airtime"
            p.equals("School fees", true) || p.equals("School Fees", true) -> "School fees"
            p in PURPOSE_CATEGORIES -> p
            else -> null
        }
    }

    private companion object {
        val PURPOSE_CATEGORIES = setOf(
            "Groceries", "Food", "Transport", "Utilities", "Airtime", "Airtime/Data", "Savings",
            "Entertainment", "Shopping", "Rent", "Health", "School fees", "Family support"
        )
    }
}
