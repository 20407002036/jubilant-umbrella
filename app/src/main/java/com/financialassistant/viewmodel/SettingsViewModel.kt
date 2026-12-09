package com.financialassistant.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.financialassistant.data.repository.TransactionRepository
import com.financialassistant.security.EncryptionManager
import com.financialassistant.sync.GoogleSheetSyncPreferences
import com.financialassistant.sync.IncomeSyncClient
import com.financialassistant.sync.SyncOutcome
import com.financialassistant.tracking.MsisdnNormalizer
import com.financialassistant.tracking.SmsSimSlotResolver
import com.financialassistant.tracking.TrackedLinePreferences
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class ImportStatus {
    IDLE, RUNNING, SUCCEEDED, FAILED
}

data class SettingsUiState(
    val hasSmsPermission: Boolean = false,
    val importStatus: ImportStatus = ImportStatus.IDLE,
    val totalTransactionsCount: Int = 0,
    val hasPhonePermission: Boolean = false,
    val trackedNumberInput: String = "",
    val trackedNumber: String = "",
    val trackedSlot: Int = TrackedLinePreferences.SLOT_UNSPECIFIED,
    val trackingMessage: String? = null,
    val sheetSyncEnabled: Boolean = false,
    val sheetOutSyncEnabled: Boolean = true,
    val sheetSyncUrl: String = "",
    val sheetSyncSecret: String = "",
    val sheetSyncMessage: String? = null,
    val sheetSyncTesting: Boolean = false
) {
    val isTrackingConfigured: Boolean get() = trackedNumber.isNotBlank()
}

@HiltViewModel
class SettingsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: TransactionRepository,
    private val trackedLinePreferences: TrackedLinePreferences,
    private val googleSheetSyncPreferences: GoogleSheetSyncPreferences,
    private val incomeSyncClient: IncomeSyncClient
) : ViewModel() {

    private val sharedPrefs = EncryptionManager.getEncryptedSharedPreferences(context)
    private val workManager = WorkManager.getInstance(context)

    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    init {
        // Track transaction counts dynamically
        viewModelScope.launch {
            repository.getAllTransactions().collect { list ->
                _uiState.value = _uiState.value.copy(
                    totalTransactionsCount = list.size
                )
            }
        }
        checkImportStatus()
        restoreTrackedLine()
        restoreSheetSync()
    }

    fun setSmsPermissionGranted(granted: Boolean) {
        _uiState.value = _uiState.value.copy(hasSmsPermission = granted)
    }

    fun setPhonePermissionGranted(granted: Boolean) {
        _uiState.value = _uiState.value.copy(hasPhonePermission = granted)
    }

    private fun restoreTrackedLine() {
        val canonical = trackedLinePreferences.trackedNumber.value
        _uiState.value = _uiState.value.copy(
            trackedNumber = canonical.orEmpty(),
            trackedNumberInput = if (canonical.isNullOrBlank()) "" else MsisdnNormalizer.format(canonical),
            trackedSlot = trackedLinePreferences.trackedSlot.value
        )
    }

    fun onTrackedNumberInputChange(value: String) {
        _uiState.value = _uiState.value.copy(
            trackedNumberInput = value,
            trackingMessage = null
        )
    }

    /**
     * Validates and stores the tracked number, then tries to auto-detect the SIM slot
     * it belongs to (requires the phone permissions).
     */
    fun saveTrackedLine() {
        val canonical = MsisdnNormalizer.normalize(_uiState.value.trackedNumberInput)
        if (canonical == null) {
            _uiState.value = _uiState.value.copy(
                trackingMessage = "Enter a valid Safaricom number, e.g. 0712 345 678."
            )
            return
        }

        val detectedSlot = if (_uiState.value.hasPhonePermission) {
            SmsSimSlotResolver.findSlotForNumber(context, canonical)
        } else {
            null
        }

        val slot = detectedSlot ?: TrackedLinePreferences.SLOT_UNSPECIFIED
        trackedLinePreferences.save(canonical, slot)

        _uiState.value = _uiState.value.copy(
            trackedNumber = canonical,
            trackedNumberInput = MsisdnNormalizer.format(canonical),
            trackedSlot = slot,
            trackingMessage = when {
                slot != TrackedLinePreferences.SLOT_UNSPECIFIED -> "Tracking incoming payments on SIM ${slot + 1}."
                !_uiState.value.hasPhonePermission -> "Saved. Allow phone access to auto-detect the SIM, or pick the slot below."
                else -> "Saved, but the SIM slot could not be detected. Pick it below."
            }
        )
    }

    fun selectTrackedSlot(slot: Int) {
        if (_uiState.value.trackedNumber.isBlank()) return
        trackedLinePreferences.updateSlot(slot)
        _uiState.value = _uiState.value.copy(
            trackedSlot = slot,
            trackingMessage = "Tracking incoming payments on SIM ${slot + 1}."
        )
    }

    fun clearTrackedLine() {
        trackedLinePreferences.clear()
        _uiState.value = _uiState.value.copy(
            trackedNumber = "",
            trackedNumberInput = "",
            trackedSlot = TrackedLinePreferences.SLOT_UNSPECIFIED,
            trackingMessage = null
        )
    }

    private fun restoreSheetSync() {
        _uiState.value = _uiState.value.copy(
            sheetSyncEnabled = googleSheetSyncPreferences.enabled.value,
            sheetOutSyncEnabled = googleSheetSyncPreferences.outEnabled.value,
            sheetSyncUrl = googleSheetSyncPreferences.webAppUrl.value,
            sheetSyncSecret = googleSheetSyncPreferences.secret.value
        )
    }

    fun onSheetSyncEnabledChange(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(
            sheetSyncEnabled = enabled,
            sheetSyncMessage = null
        )
        // Persist the switch immediately; the endpoint and secret still need Save.
        googleSheetSyncPreferences.setEnabled(enabled)
    }

    fun onSheetOutSyncEnabledChange(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(
            sheetOutSyncEnabled = enabled,
            sheetSyncMessage = null
        )
        // Persist the switch immediately; the endpoint and secret still need Save.
        googleSheetSyncPreferences.setOutEnabled(enabled)
    }

    fun onSheetSyncUrlChange(value: String) {
        _uiState.value = _uiState.value.copy(
            sheetSyncUrl = value,
            sheetSyncMessage = null
        )
    }

    fun onSheetSyncSecretChange(value: String) {
        _uiState.value = _uiState.value.copy(
            sheetSyncSecret = value,
            sheetSyncMessage = null
        )
    }

    /** Persists the Google Sheet endpoint and shared secret. */
    fun saveSheetSync() {
        val url = _uiState.value.sheetSyncUrl.trim()
        val secret = _uiState.value.sheetSyncSecret.trim()
        if (url.isNotEmpty() && !url.startsWith("https://")) {
            _uiState.value = _uiState.value.copy(
                sheetSyncMessage = "The web app URL must start with https://."
            )
            return
        }

        googleSheetSyncPreferences.save(
            enabled = _uiState.value.sheetSyncEnabled,
            webAppUrl = url,
            secret = secret
        )

        _uiState.value = _uiState.value.copy(
            sheetSyncUrl = url,
            sheetSyncSecret = secret,
            sheetSyncMessage = when {
                !_uiState.value.sheetSyncEnabled && !_uiState.value.sheetOutSyncEnabled ->
                    "Saved. Turn on at least one sync option to start logging transactions."
                url.isBlank() ->
                    "Saved. Add the Apps Script web app URL to start."
                else ->
                    buildString {
                        append("Saved. ")
                        if (_uiState.value.sheetSyncEnabled) append("Money received on your tracked line goes to the ledger. ")
                        if (_uiState.value.sheetOutSyncEnabled) append("Money out goes to the MoneyOut tab.")
                    }.trim()
            }
        )
    }

    /** Checks that the web app URL and shared secret are reachable. */
    fun sendSheetSyncTestRow() {
        val url = _uiState.value.sheetSyncUrl.trim()
        val secret = _uiState.value.sheetSyncSecret.trim()
        if (!url.startsWith("https://")) {
            _uiState.value = _uiState.value.copy(
                sheetSyncMessage = "Add the https:// Apps Script web app URL first."
            )
            return
        }

        googleSheetSyncPreferences.save(
            enabled = _uiState.value.sheetSyncEnabled,
            webAppUrl = url,
            secret = secret
        )
        _uiState.value = _uiState.value.copy(
            sheetSyncUrl = url,
            sheetSyncSecret = secret,
            sheetSyncTesting = true,
            sheetSyncMessage = "Checking the connection..."
        )

        viewModelScope.launch {
            val message = when (val outcome = incomeSyncClient.sendTest()) {
                SyncOutcome.Success -> "Test request accepted. The script is reachable."
                SyncOutcome.NotConfigured -> "Add the Apps Script web app URL first."
                SyncOutcome.Unauthorized -> "The secret did not match the script."
                is SyncOutcome.Rejected -> "The script rejected the request: ${outcome.message ?: "HTTP ${outcome.code}"}."
                is SyncOutcome.Retry -> "Could not reach the script. Check the /exec URL, access, and deployment."
            }
            _uiState.value = _uiState.value.copy(
                sheetSyncTesting = false,
                sheetSyncMessage = message
            )
        }
    }

    private fun checkImportStatus() {
        val savedStatus = sharedPrefs.getString("import_status", ImportStatus.IDLE.name) ?: ImportStatus.IDLE.name
        _uiState.value = _uiState.value.copy(
            importStatus = ImportStatus.valueOf(savedStatus)
        )
    }

    fun triggerHistoricalSmsImport() {
        _uiState.value = _uiState.value.copy(importStatus = ImportStatus.RUNNING)
        sharedPrefs.edit().putString("import_status", ImportStatus.RUNNING.name).apply()

        // Build worker request
        val importRequest = OneTimeWorkRequestBuilder<com.financialassistant.workers.SmsImportWorker>()
            .addTag("sms_import_work")
            .build()

        workManager.enqueue(importRequest)

        // Monitor worker execution status
        viewModelScope.launch {
            workManager.getWorkInfoByIdFlow(importRequest.id).collect { workInfo ->
                if (workInfo != null) {
                    when (workInfo.state) {
                        WorkInfo.State.SUCCEEDED -> {
                            _uiState.value = _uiState.value.copy(importStatus = ImportStatus.SUCCEEDED)
                            sharedPrefs.edit().putString("import_status", ImportStatus.SUCCEEDED.name).apply()
                        }
                        WorkInfo.State.FAILED -> {
                            _uiState.value = _uiState.value.copy(importStatus = ImportStatus.FAILED)
                            sharedPrefs.edit().putString("import_status", ImportStatus.FAILED.name).apply()
                        }
                        else -> { /* Do nothing while in progress */ }
                    }
                }
            }
        }
    }

    fun clearAllData() {
        viewModelScope.launch {
            repository.clearAllData()
            _uiState.value = _uiState.value.copy(
                importStatus = ImportStatus.IDLE
            )
            sharedPrefs.edit().remove("import_status").apply()
        }
    }
}
