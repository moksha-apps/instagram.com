package applet

import org.junit.Assert.assertEquals
import org.junit.Test

class ReceiptStepTest {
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
