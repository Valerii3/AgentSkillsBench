package koogbench.task05

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.FunctionalAIAgent
import ai.koog.agents.core.agent.functionalStrategy
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.asTools
import ai.koog.prompt.executor.model.PromptExecutor

class Notebook {
    private val notes = mutableListOf<String>()

    fun add(note: String) {
        notes += note
    }

    fun list(): List<String> = notes.toList()

    fun search(query: String): List<String> =
        notes.filter { it.contains(query, ignoreCase = true) }

    fun clear() {
        notes.clear()
    }
}

@LLMDescription("Tools for managing a small in-memory notebook")
private class NotebookToolSet(
    private val notebook: Notebook,
) : ToolSet {
    @Tool("addNote")
    @LLMDescription("Append a note to the notebook")
    fun addNote(
        @LLMDescription("Note content")
        content: String,
    ): String {
        notebook.add(content)
        return "Added note."
    }

    @Tool("listNotes")
    @LLMDescription("List all notes currently stored in the notebook")
    fun listNotes(): String {
        val notes = notebook.list()
        return if (notes.isEmpty()) {
            "No notes."
        } else {
            notes.joinToString(separator = "\n") { "- $it" }
        }
    }

    @Tool("searchNotes")
    @LLMDescription("Search notebook notes case-insensitively")
    fun searchNotes(
        @LLMDescription("Search query")
        query: String,
    ): String {
        val matches = notebook.search(query)
        return if (matches.isEmpty()) {
            "No matching notes."
        } else {
            matches.joinToString(separator = "\n") { "- $it" }
        }
    }

    @Tool("clearNotes")
    @LLMDescription("Clear all notes from the notebook")
    fun clearNotes(): String {
        notebook.clear()
        return "Notebook cleared."
    }
}

fun buildAgent(
    executor: PromptExecutor,
    notebook: Notebook,
    installExtraFeatures: FunctionalAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tools(NotebookToolSet(notebook).asTools())
    }

    val strategy = functionalStrategy<String, String> { input ->
        val response = requestLLM(input)
        response.asAssistantMessage().content
    }

    return AIAgent(
        promptExecutor = executor,
        strategy = strategy,
        toolRegistry = toolRegistry,
    ) {
        installExtraFeatures()
    }
}
