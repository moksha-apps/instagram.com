package applet

internal enum class ReceiptStep { WAIT, REMOVE, ASK, REVIEW }

/** Only call after a successful lookup. A failed lookup leaves the journal intact. */
internal fun receiptStep(status: String?, quiet: Boolean): ReceiptStep = when (status) {
    null -> ReceiptStep.REMOVE
    "confirmed", "cancelled", "rejected" -> ReceiptStep.REVIEW
    "uncertain" -> if (quiet) ReceiptStep.REVIEW else ReceiptStep.ASK
    else -> ReceiptStep.WAIT
}

/** A late site answer can resolve an uncertain receipt, never an in-flight one. */
internal fun lateOutcome(status: String?, accepted: Boolean?): Outcome = when (status) {
    "confirmed" -> if (accepted == false) Outcome.UNSURE else Outcome.DONE
    "cancelled", "rejected" -> if (accepted == true) Outcome.UNSURE else Outcome.FAILED
    "uncertain" -> when (accepted) {
        true -> Outcome.DONE
        false -> Outcome.FAILED
        null -> Outcome.UNSURE
    }
    else -> Outcome.UNSURE
}
