package applet

internal enum class EventType(val label: String) {
    ALL("All activity"), LIKES("Likes"), COMMENTS("Comments and replies"),
    MENTIONS("Mentions and tags"), FOLLOWS("Followers"), OTHER("Other activity")
}

// Use the structured event type. Never infer the action from a person's message.
internal fun eventType(name: String): EventType {
    val kind = name.lowercase()
    return when {
        "mention" in kind || "tagged" in kind -> EventType.MENTIONS
        "like" in kind -> EventType.LIKES
        "comment" in kind || "reply" in kind -> EventType.COMMENTS
        "follow" in kind -> EventType.FOLLOWS
        else -> EventType.OTHER
    }
}

internal enum class CommentOrder(val label: String) {
    PERSONAL("For you"), RECENT("Most recent"), VERIFIED("Meta Verified"), FOLLOWING("People you follow")
}

internal fun withinEditWindow(sent: Long, now: Long) =
    sent > 0 && sent <= now && now - sent < 15 * 60_000L

internal fun catchesUp(atSeconds: Long, nowSeconds: Long) =
    atSeconds > 0 && nowSeconds - atSeconds >= 3 * 24 * 60 * 60

internal const val MAX_UPLOAD_BYTES = 100_000_000L

internal fun fileProblem(type: String?, bytes: Long): String? = when {
    type !in setOf("image/jpeg", "image/png", "video/mp4") -> "Choose a JPG, PNG or MP4 file."
    bytes <= 0 -> "The file is empty or its size is unknown. Choose a local copy."
    bytes > MAX_UPLOAD_BYTES -> "Choose a file up to 100 MB."
    else -> null
}

internal fun matchesPost(query: String, handle: String, caption: String, place: String, audio: String): Boolean {
    if (query.startsWith("@")) return handle.contains(query.drop(1), ignoreCase = true)
    return handle.contains(query, true) || caption.contains(query, true) ||
        place.contains(query, true) || audio.contains(query, true)
}

internal fun friendContext(author: String, following: Boolean, likers: List<String>, hidden: Boolean): String? = when {
    following -> "You follow @$author"
    !hidden && likers.isNotEmpty() -> "Liked by @" + likers.first() + when (likers.size) { 1 -> ""; 2 -> " and @" + likers[1]; else -> " and ${likers.size - 1} others you follow" }
    else -> null
}
