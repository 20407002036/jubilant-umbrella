package com.financialassistant.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.financialassistant.data.entities.TransactionEntity
import com.financialassistant.data.repository.TransactionRepository
import com.financialassistant.sync.GoogleSheetSyncPreferences
import com.financialassistant.sync.SheetSyncScheduler
import com.financialassistant.sync.TrackedOutflowFilter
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
    private val preferences: GoogleSheetSyncPreferences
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

    /** Saves the purpose locally and, for outgoing money, refreshes the sheet row. */
    fun saveNote() {
        val transaction = transaction.value ?: return
        val receipt = transaction.receiptNumber
        viewModelScope.launch {
            _busy.value = true
            repository.updateTransactionNote(receipt, _note.value.trim())

            if (transaction.type == "RECEIVED") {
                _message.value = "Note saved on this device."
            } else {
                // Force a fresh write so an already-synced row is updated, not duplicated.
                repository.resetTransactionSynced(receipt)
                if (preferences.isOutConfigured() && TrackedOutflowFilter.isOutgoing(transaction.type)) {
                    sheetSyncScheduler.enqueue(receipt)
                    _message.value = "Purpose saved. The MoneyOut row will be updated in the sheet."
                } else {
                    _message.value = "Purpose saved on this device. Enable money-out sync in Settings to send it."
                }
            }
            _busy.value = false
        }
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
}
