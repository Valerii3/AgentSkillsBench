package koogbench.task05

class Notebook {
    private val notes = mutableListOf<String>()

    fun add(note: String) {
        notes += note
    }

    fun list(): List<String> = notes.toList()

    fun search(query: String): List<String> {
        val needle = query.trim()
        if (needle.isEmpty()) {
            return emptyList()
        }

        return notes.filter { it.contains(needle, ignoreCase = true) }
    }

    fun clear() {
        notes.clear()
    }
}
