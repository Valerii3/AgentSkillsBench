package koogbench.task05

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.FunctionalAIAgent
import ai.koog.agents.core.agent.functionalStrategy
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.asTools
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

private const val SYSTEM_PROMPT = """
You manage a small notebook for the user.
Use notebook tools to add, list, search, and clear notes.
Use as many tool calls as needed to complete the request.
Always return a short natural-language answer grounded in the tool results.
"""

class Notebook {
    private val notes = mutableListOf<String>()

    fun add(note: String) {
        notes += note
    }

    fun list(): List<String> = notes.toList()

    fun search(query: String): List<String> {
        val needle = query.lowercase()
        return notes.filter { it.lowercase().contains(needle) }
    }

    fun clear() {
        notes.clear()
    }
}

@LLMDescription("Tools for managing an in-memory notebook.")
class NotebookToolSet(
    private val notebook: Notebook,
) : ToolSet {
    @Tool("addNote")
    @LLMDescription("Append a note to the notebook.")
    fun addNote(
        @LLMDescription("The note content to append to the notebook.")
        content: String,
    ): String {
        notebook.add(content)
        return "Added note."
    }

    @Tool("listNotes")
    @LLMDescription("List all notes currently stored in the notebook.")
    fun listNotes(): String = formatNotes(notebook.list(), emptyMessage = "No notes.")

    @Tool("searchNotes")
    @LLMDescription("Search for notes containing the query, case-insensitively.")
    fun searchNotes(
        @LLMDescription("The case-insensitive text to look for in saved notes.")
        query: String,
    ): String = formatNotes(notebook.search(query), emptyMessage = "No matching notes.")

    @Tool("clearNotes")
    @LLMDescription("Remove every note from the notebook.")
    fun clearNotes(): String {
        notebook.clear()
        return "Cleared all notes."
    }

    private fun formatNotes(notes: List<String>, emptyMessage: String): String {
        if (notes.isEmpty()) {
            return emptyMessage
        }

        return notes.mapIndexed { index, note -> "${index + 1}. $note" }.joinToString("\n")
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

    return FunctionalAIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = SYSTEM_PROMPT.trimIndent(),
        temperature = 0.0,
        maxIterations = 20,
        strategy = strategy,
        toolRegistry = toolRegistry,
    ) {
        installExtraFeatures()
    }
}
