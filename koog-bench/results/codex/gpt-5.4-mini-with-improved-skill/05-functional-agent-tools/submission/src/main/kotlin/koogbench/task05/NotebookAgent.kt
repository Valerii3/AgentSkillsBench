package koogbench.task05

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.FunctionalAIAgent
import ai.koog.agents.core.agent.functionalStrategy
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.tools
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.message.Message

class Notebook {
    private val notes = mutableListOf<String>()

    fun add(note: String) {
        notes += note
    }

    fun list(): List<String> = notes.toList()

    fun search(query: String): List<String> {
        val normalizedQuery = query.lowercase()
        return notes.filter { it.lowercase().contains(normalizedQuery) }
    }

    fun clear() {
        notes.clear()
    }
}

@LLMDescription("Tools for managing an in-memory notebook.")
private class NotebookTools(
    private val notebook: Notebook,
) : ToolSet {
    @Tool(customName = "addNote")
    @LLMDescription("Add a note to the notebook and return a short confirmation.")
    fun addNote(
        @LLMDescription("The note content to add.") content: String,
    ): String {
        notebook.add(content)
        return "Added note."
    }

    @Tool(customName = "listNotes")
    @LLMDescription("List all notebook notes as text.")
    fun listNotes(): String {
        val notes = notebook.list()
        return if (notes.isEmpty()) {
            "No notes."
        } else {
            notes.joinToString(separator = "\n")
        }
    }

    @Tool(customName = "searchNotes")
    @LLMDescription("Search the notebook for notes containing a query, case-insensitively.")
    fun searchNotes(
        @LLMDescription("The search query.") query: String,
    ): String {
        val matches = notebook.search(query)
        return if (matches.isEmpty()) {
            "No matching notes."
        } else {
            matches.joinToString(separator = "\n")
        }
    }

    @Tool(customName = "clearNotes")
    @LLMDescription("Clear all notebook notes and return a short confirmation.")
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
        tools(NotebookTools(notebook))
    }

    val strategy = functionalStrategy<String, String>("notebookStrategy") { input ->
        var responses = requestLLMMultiple(input)

        while (containsToolCalls(responses)) {
            val pendingCalls = extractToolCalls(responses)
            val results = executeMultipleTools(pendingCalls)
            responses = sendMultipleToolResults(results)
        }

        val finalResponse = responses.firstOrNull()
        (finalResponse as? Message.Assistant)?.content.orEmpty()
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = "You manage a user's notebook. Use the notebook tools when needed. Keep responses short and natural.",
        toolRegistry = toolRegistry,
        strategy = strategy,
        maxIterations = 20,
        installFeatures = installExtraFeatures,
    )
}
