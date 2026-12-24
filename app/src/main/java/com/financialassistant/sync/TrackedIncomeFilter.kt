package com.financialassistant.sync

/**
 * Decides whether a freshly saved transaction belongs to the incoming payments the
 * user wants mirrored to Google Sheets: money received on the tracked line.
 *
 * Outgoing money is handled by [TrackedOutflowFilter] and never passes here.
 */
object TrackedIncomeFilter {

    /**
     * @param transactionType `RECEIVED`, `SENT`, ... as stored in the database.
     * @param simSlot SIM slot the SMS arrived on, or -1 when it could not be resolved.
     * @param trackedNumber Canonical number saved in Settings, or blank when unset.
     * @param trackedSlot SIM slot saved in Settings, or -1 when not configured.
     */
    fun shouldSync(
        transactionType: String,
        simSlot: Int,
        trackedNumber: String,
        trackedSlot: Int
    ): Boolean {
        if (transactionType != "RECEIVED") return false
        return TrackedLineFilter.belongsToTrackedLine(
            simSlot = simSlot,
            trackedNumber = trackedNumber,
            trackedSlot = trackedSlot
        )
    }
}
