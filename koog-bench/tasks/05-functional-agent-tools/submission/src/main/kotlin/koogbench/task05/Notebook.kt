package koogbench.task05

class Notebook {
    private val notes = mutableListOf<String>()

    fun add(note: String) {
        notes.add(note)
    }

    fun list(): List<String> {
        return notes.toList()
    }

    fun search(query: String): List<String> {
        val lowerQuery = query.lowercase()
        return notes.filter { it.lowercase().contains(lowerQuery) }
    }

    fun clear() {
        notes.clear()
    }
}
