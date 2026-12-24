package com.financialassistant.sync

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.financialassistant.data.repository.TransactionRepository
import com.financialassistant.tracking.TrackedLinePreferences
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import timber.log.Timber

/**
 * Sends a single transaction to the configured Google Sheet. Runs as a background
 * job so the SMS broadcast receiver never performs network I/O.
 *
 * Incoming payments go to the contribution ledger; outgoing money goes to the
 * "MoneyOut" tab. Both destinations share the same receipt-based idempotency.
 */
@HiltWorker
class SheetSyncWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val repository: TransactionRepository,
    private val preferences: GoogleSheetSyncPreferences,
    private val client: IncomeSyncClient,
    private val trackedLinePreferences: TrackedLinePreferences
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val receiptNumber = inputData.getString(KEY_RECEIPT_NUMBER) ?: return Result.failure()

        if (preferences.webAppUrl.value.isBlank()) return Result.success()

        val transaction = repository.getTransactionByReceipt(receiptNumber)
            ?: return Result.success()

        // Re-check the tracked line here, not just at enqueue time, so manual
        // re-syncs and note edits cannot leak unrelated transactions to the sheet.
        if (!TrackedLineFilter.belongsToTrackedLine(
                simSlot = transaction.simSlot,
                trackedNumber = trackedLinePreferences.trackedNumber.value.orEmpty(),
                trackedSlot = trackedLinePreferences.trackedSlot.value
            )
        ) {
            return Result.success()
        }

        // Never write the same row twice for one destination.
        if (transaction.syncedAt > 0L) return Result.success()

        val outcome = when {
            transaction.type == "RECEIVED" && preferences.enabled.value ->
                client.send(transaction)

            TrackedOutflowFilter.isOutgoing(transaction.type) && preferences.outEnabled.value ->
                client.sendExpense(transaction)

            else -> return Result.success()
        }

        return when (outcome) {
            SyncOutcome.Success -> {
                repository.markTransactionSynced(receiptNumber, System.currentTimeMillis())
                Timber.d("Synced transaction $receiptNumber (${transaction.type}) to Google Sheet")
                Result.success()
            }

            SyncOutcome.NotConfigured -> Result.success()

            SyncOutcome.Unauthorized -> {
                Timber.w("Google Sheet sync rejected the shared secret for $receiptNumber")
                Result.failure()
            }

            is SyncOutcome.Rejected -> {
                Timber.w("Google Sheet sync rejected $receiptNumber: HTTP ${outcome.code} ${outcome.message}")
                Result.failure()
            }

            is SyncOutcome.Retry -> {
                if (runAttemptCount + 1 >= MAX_ATTEMPTS) {
                    Timber.w("Google Sheet sync gave up on $receiptNumber after ${runAttemptCount + 1} attempts")
                    Result.failure()
                } else {
                    Result.retry()
                }
            }
        }
    }

    companion object {
        const val KEY_RECEIPT_NUMBER = "receipt_number"
        private const val MAX_ATTEMPTS = 5
    }
}
