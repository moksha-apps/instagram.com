package applet

import org.junit.Assert.assertEquals
import org.junit.Test

class ReceiptStepTest {
    @Test fun delayedAnswersCannotReleaseAnInFlightOrContradictoryReceipt() {
        for (status in listOf(null, "dispatched", "unknown")) {
            assertEquals(Outcome.UNSURE, lateOutcome(status, true))
            assertEquals(Outcome.UNSURE, lateOutcome(status, false))
        }
        assertEquals(Outcome.UNSURE, lateOutcome("confirmed", false))
        assertEquals(Outcome.UNSURE, lateOutcome("rejected", true))
        assertEquals(Outcome.UNSURE, lateOutcome("cancelled", true))
        assertEquals(Outcome.UNSURE, lateOutcome("uncertain", null))
        assertEquals(Outcome.DONE, lateOutcome("uncertain", true))
        assertEquals(Outcome.FAILED, lateOutcome("uncertain", false))
        assertEquals(Outcome.DONE, lateOutcome("confirmed", null))
        assertEquals(Outcome.FAILED, lateOutcome("rejected", null))
    }

    @Test fun separatesAnAbsentReceiptFromAnUnfinishedOne() {
        for (quiet in listOf(true, false)) {
            assertEquals(ReceiptStep.REMOVE, receiptStep(null, quiet))
            assertEquals(ReceiptStep.WAIT, receiptStep("dispatched", quiet))
            assertEquals(ReceiptStep.WAIT, receiptStep("unknown", quiet))
        }
    }

    @Test fun requiresAcknowledgementOnlyWhenAnEffectCouldHaveHappened() {
        assertEquals(ReceiptStep.ASK, receiptStep("uncertain", false))
        assertEquals(ReceiptStep.REVIEW, receiptStep("uncertain", true))
        for (status in listOf("confirmed", "cancelled", "rejected")) {
            assertEquals(ReceiptStep.REVIEW, receiptStep(status, false))
        }
    }
}
