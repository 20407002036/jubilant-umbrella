package com.financialassistant.sync

import com.financialassistant.tracking.SmsSimSlotResolver
import com.financialassistant.tracking.TrackedLinePreferences

/**
 * Shared rule for deciding whether a transaction belongs to the line the user is
 * tracking in Settings. Both incoming and outgoing sync use this so the two flows
 * cannot drift apart.
 */
internal object TrackedLineFilter {

    /**
     * @param simSlot SIM slot the SMS arrived on, or -1 when it could not be resolved.
     * @param trackedNumber Canonical number saved in Settings, or blank when unset.
     * @param trackedSlot SIM slot saved in Settings, or -1 when not configured.
     */
    fun belongsToTrackedLine(
        simSlot: Int,
        trackedNumber: String,
        trackedSlot: Int
    ): Boolean {
        if (trackedNumber.isBlank()) return false

        // Slot tagging is best-effort on Android. When the receiving slot could not
        // be resolved, accept the transaction rather than silently dropping it.
        if (simSlot == SmsSimSlotResolver.SLOT_UNKNOWN) return true

        // No slot configured: the tracked number is the only line being monitored.
        if (trackedSlot == TrackedLinePreferences.SLOT_UNSPECIFIED) return true

        return simSlot == trackedSlot
    }
}
