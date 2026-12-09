package com.financialassistant.sync

/**
 * Decides whether a transaction is money going out that should be logged to the
 * "MoneyOut" tab of the Google Sheet. Income and unclassifiable messages are
 * excluded; the rest follow the same tracked-line rules as incoming payments.
 */
object TrackedOutflowFilter {

    /** Outgoing types that represent real money leaving the tracked line. */
    private val OUTGOING_TYPES = setOf(
        "SENT", "PAYBILL", "WITHDRAWAL", "UTILITY", "AIRTIME"
    )

    fun isOutgoing(transactionType: String): Boolean =
        transactionType in OUTGOING_TYPES

    /**
     * @param transactionType `SENT`, `PAYBILL`, ... as stored in the database.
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
        if (!isOutgoing(transactionType)) return false
        return TrackedLineFilter.belongsToTrackedLine(
            simSlot = simSlot,
            trackedNumber = trackedNumber,
            trackedSlot = trackedSlot
        )
    }
}
