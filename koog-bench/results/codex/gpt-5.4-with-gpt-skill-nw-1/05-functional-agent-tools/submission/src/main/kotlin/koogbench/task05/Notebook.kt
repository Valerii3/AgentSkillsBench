package koogbench.task05

class Notebook {
    private val lock = Any()
    private val notes = mutableListOf<String>()

    fun add(note: String) {
        synchronized(lock) {
            notes += note
        }
    }

    fun list(): List<String> =
        synchronized(lock) {
            notes.toList()
        }

    fun search(query: String): List<String> {
        val needle = query.lowercase()
        return synchronized(lock) {
            notes.filter { it.lowercase().contains(needle) }
        }
    }

    fun clear() {
        synchronized(lock) {
            notes.clear()
        }
    }
}
