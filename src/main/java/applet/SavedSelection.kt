package applet

/** A choice belongs to one verified account and one source list. */
internal data class SavedSelection(val owner: String, val source: String?, val ids: List<String>) {
    fun current(scope: String?, available: Set<String>) =
        owner.isNotBlank() && owner == scope && ids.isNotEmpty() && ids.distinct().size == ids.size &&
            ids.all { savedNumber.matches(it) && it in available }

    fun destination(id: String, containingSelection: Set<String>) =
        id != source && savedNumber.matches(id) && id !in ids && id !in containingSelection
}

private val savedNumber = Regex("[0-9]{1,30}")

/** Reordering the cards is harmless. A missing, duplicated or renamed destination needs a fresh choice. */
internal fun selectedFolders(selected: List<Folder>, available: List<Folder>): Boolean =
    selected.isNotEmpty() && selected.distinctBy { it.id }.size == selected.size && selected.all { folder ->
        savedNumber.matches(folder.id) && folder.name.isNotBlank() &&
            available.singleOrNull { it.id == folder.id }?.name == folder.name
    }

internal fun selectable(id: String, code: String, file: String, saved: Boolean, changing: Boolean) =
    saved && !changing && savedNumber.matches(id) && Site.isCode(code) && file.isNotBlank()

/** Each result must be final before the next post can start. There is no replay on return. */
internal suspend fun SavedSelection.unsave(
    valid: (String) -> Boolean,
    remove: suspend (String) -> Outcome,
    confirmed: (String) -> Unit
): Int {
    var count = 0
    for (id in ids) {
        if (!valid(id) || remove(id) != Outcome.DONE) break
        confirmed(id)
        count++
    }
    return count
}
