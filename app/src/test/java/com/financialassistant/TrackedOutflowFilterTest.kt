package com.financialassistant

import com.financialassistant.sync.TrackedOutflowFilter
import com.financialassistant.tracking.SmsSimSlotResolver
import com.financialassistant.tracking.TrackedLinePreferences
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackedOutflowFilterTest {

    private val trackedNumber = "254712345678"

    @Test
    fun outgoingTypesAreRecognised() {
        listOf("SENT", "PAYBILL", "WITHDRAWAL", "UTILITY", "AIRTIME").forEach {
            assertTrue(TrackedOutflowFilter.isOutgoing(it))
        }
        assertFalse(TrackedOutflowFilter.isOutgoing("RECEIVED"))
        assertFalse(TrackedOutflowFilter.isOutgoing("UNKNOWN"))
    }

    @Test
    fun moneyOutOnTrackedSlotIsSynced() {
        assertTrue(
            TrackedOutflowFilter.shouldSync(
                transactionType = "SENT",
                simSlot = 1,
                trackedNumber = trackedNumber,
                trackedSlot = 1
            )
        )
    }

    @Test
    fun receivedTransactionsAreNeverSyncedAsOutflow() {
        assertFalse(
            TrackedOutflowFilter.shouldSync(
                transactionType = "RECEIVED",
                simSlot = 1,
                trackedNumber = trackedNumber,
                trackedSlot = 1
            )
        )
    }

    @Test
    fun unknownTypeIsNeverSynced() {
        assertFalse(
            TrackedOutflowFilter.shouldSync(
                transactionType = "UNKNOWN",
                simSlot = 1,
                trackedNumber = trackedNumber,
                trackedSlot = 1
            )
        )
    }

    @Test
    fun noTrackedNumberDisablesSync() {
        assertFalse(
            TrackedOutflowFilter.shouldSync(
                transactionType = "PAYBILL",
                simSlot = 1,
                trackedNumber = "",
                trackedSlot = 1
            )
        )
    }

    @Test
    fun moneyOutOnAnotherSlotIsIgnored() {
        assertFalse(
            TrackedOutflowFilter.shouldSync(
                transactionType = "WITHDRAWAL",
                simSlot = 0,
                trackedNumber = trackedNumber,
                trackedSlot = 1
            )
        )
    }

    @Test
    fun unknownSlotIsStillSynced() {
        assertTrue(
            TrackedOutflowFilter.shouldSync(
                transactionType = "UTILITY",
                simSlot = SmsSimSlotResolver.SLOT_UNKNOWN,
                trackedNumber = trackedNumber,
                trackedSlot = 1
            )
        )
    }

    @Test
    fun unspecifiedTrackedSlotAcceptsAnyResolvedSlot() {
        assertTrue(
            TrackedOutflowFilter.shouldSync(
                transactionType = "AIRTIME",
                simSlot = 0,
                trackedNumber = trackedNumber,
                trackedSlot = TrackedLinePreferences.SLOT_UNSPECIFIED
            )
        )
    }
}
