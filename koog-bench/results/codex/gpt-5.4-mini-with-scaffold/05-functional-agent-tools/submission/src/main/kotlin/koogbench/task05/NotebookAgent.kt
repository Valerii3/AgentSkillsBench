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

class Notebook {
    private val notes = mutableListOf<String>()

    @Synchronized
    fun add(note: String) {
        notes += note
    }

    @Synchronized
    fun list(): List<String> = notes.toList()

    @Synchronized
    fun search(query: String): List<String> =
        notes.filter { it.contains(query, ignoreCase = true) }

    @Synchronized
    fun clear() {
        notes.clear()
    }
}

private const val SYSTEM_PROMPT = """
You are a concise notebook assistant.
Use the notebook tools to add, list, search, and clear notes.
If the user asks for multiple notebook actions, perform the needed tool calls before answering.
Return a short natural-language reply that reflects the tool results.
""".trimIndent()

private class NotebookTools(
    private val notebook: Notebook,
) : ToolSet {
    @Tool("addNote")
    @LLMDescription("Add a note to the notebook.")
    fun addNote(
        @LLMDescription("The note content to store.")
        content: String,
    ): String {
        notebook.add(content)
        return "Added note."
    }

    @Tool("listNotes")
    @LLMDescription("List all current notebook notes.")
    fun listNotes(): String {
        val notes = notebook.list()
        return formatNotes(notes, emptyMessage = "Notebook is empty.")
    }

    @Tool("searchNotes")
    @LLMDescription("Search notebook notes using a case-insensitive substring match.")
    fun searchNotes(
        @LLMDescription("The search query.")
        query: String,
    ): String {
        val matches = notebook.search(query)
        return formatNotes(matches, emptyMessage = "No matching notes.")
    }

    @Tool("clearNotes")
    @LLMDescription("Clear all notes from the notebook.")
    fun clearNotes(): String {
        notebook.clear()
        return "Cleared all notes."
    }
}

private fun formatNotes(notes: List<String>, emptyMessage: String): String =
    if (notes.isEmpty()) {
        emptyMessage
    } else {
        notes.mapIndexed { index, note -> "${index + 1}. $note" }.joinToString(separator = "\n")
    }

fun buildAgent(
    executor: PromptExecutor,
    notebook: Notebook,
    installExtraFeatures: FunctionalAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tools(NotebookTools(notebook).asTools())
    }

    val strategy = functionalStrategy<String, String> { input ->
        var responses = requestLLMMultiple(input)
        while (responses.containsToolCalls()) {
            val pendingCalls = extractToolCalls(responses)
            val results = executeMultipleTools(pendingCalls)
            responses = sendMultipleToolResults(results)
        }
        responses.single().asAssistantMessage().content
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4o,
        systemPrompt = SYSTEM_PROMPT,
        toolRegistry = toolRegistry,
        strategy = strategy,
        installFeatures = installExtraFeatures,
    )
}
