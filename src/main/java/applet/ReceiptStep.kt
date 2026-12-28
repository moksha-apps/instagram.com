package applet

internal enum class ReceiptStep { WAIT, REMOVE, ASK, REVIEW }

/** Only call after a successful lookup. A failed lookup leaves the journal intact. */
internal fun receiptStep(status: String?, quiet: Boolean): ReceiptStep = when (status) {
    null -> ReceiptStep.REMOVE
    "confirmed", "cancelled", "rejected" -> ReceiptStep.REVIEW
    "uncertain" -> if (quiet) ReceiptStep.REVIEW else ReceiptStep.ASK
    else -> ReceiptStep.WAIT
}
