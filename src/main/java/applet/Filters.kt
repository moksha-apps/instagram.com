package applet

/** A phone preference can hide more than Instagram does. It never grants access. */
internal data class CountRules(val local: Boolean = false, val instagram: Boolean = false) {
    fun hide(author: String, viewer: String?, restricted: Boolean = false): Boolean =
        restricted || (local || instagram) && (viewer.isNullOrBlank() || author != viewer)

    fun hideComment(author: String, viewer: String?) = local && (viewer.isNullOrBlank() || author != viewer)
}

internal fun App.hideCounts(post: Post): Boolean {
    val session = live ?: return true
    val current = session.feeds.now(post)
    val viewer = session.account.self?.id
    val restricted = current.hidden || current.author.id != viewer && session.feeds.mark(current).restricted
    return library.counts.hide(current.author.id, viewer, restricted)
}

internal fun visibleCount(value: Long, hidden: Boolean) = if (hidden) 0L else value.coerceAtLeast(0)

internal fun countLabel(action: String, value: Long) = if (value > 0) "$action, $value" else action

// Some generated descriptions start with a compact engagement summary.
// Keep the actual image description and carousel position available to TalkBack.
private val metric = Regex("""(?i)(?<![\p{L}\p{N}])\p{N}[\p{N}.,\p{Zs}]*[kmb]?\s*(?:likes?|plays?|views?|shares?|reposts?)\b(?=\s*(?:$|[,.;·|:\n–—-]))[,. ·]*""")

internal fun mediaDescription(alt: String, hidden: Boolean): String =
    if (hidden) metric.replace(alt, "").trim() else alt

internal const val FILTER_TERMS = "hidden hide counts likes and shares reposts views plays comments phone personal custom word list words phrases emoji requests message messages filter"
