package koogbench.task05

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.FunctionalAIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.tools
import ai.koog.agents.ext.agent.chatAgentStrategy
import ai.koog.prompt.executor.model.PromptExecutor

class Notebook {
    private val notes = mutableListOf<String>()

    @Synchronized
    fun add(note: String) {
        notes.add(note)
    }

    @Synchronized
    fun list(): List<String> = notes.toList()

    @Synchronized
    fun search(query: String): List<String> {
        val needle = query.lowercase()
        return notes.filter { it.lowercase().contains(needle) }
    }

    @Synchronized
    fun clear() {
        notes.clear()
    }
}

@LLMDescription("Tools for managing a small notebook of text notes")
class NotebookTools(
    private val notebook: Notebook,
) : ToolSet {
    @Tool
    @LLMDescription("Add a note to the notebook")
    fun addNote(
        @LLMDescription("The text to store in the notebook")
        content: String,
    ): String {
        notebook.add(content)
        return "Added note."
    }

    @Tool
    @LLMDescription("List all notes currently stored in the notebook")
    fun listNotes(): String {
        val notes = notebook.list()
        return if (notes.isEmpty()) {
            "No notes."
        } else {
            notes.joinToString(separator = "\n")
        }
    }

    @Tool
    @LLMDescription("Search notebook notes for matching text")
    fun searchNotes(
        @LLMDescription("Search text to match against stored notes")
        query: String,
    ): String {
        val matches = notebook.search(query)
        return if (matches.isEmpty()) {
            "No matching notes."
        } else {
            matches.joinToString(separator = "\n")
        }
    }

    @Tool
    @LLMDescription("Remove all notes from the notebook")
    fun clearNotes(): String {
        notebook.clear()
        return "Cleared notebook."
    }
}

fun buildAgent(
    executor: PromptExecutor,
    notebook: Notebook,
    installExtraFeatures: FunctionalAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tools(NotebookTools(notebook))
    }

    return AIAgent(
        promptExecutor = executor,
        strategy = chatAgentStrategy(),
        toolRegistry = toolRegistry,
        systemPrompt = """
            You manage a notebook of short text notes.
            Use the notebook tools when the user asks to add, list, search, or clear notes.
            Keep responses brief and natural.
        """.trimIndent(),
        maxIterations = 20,
    ) {
        installExtraFeatures()
    }
}
