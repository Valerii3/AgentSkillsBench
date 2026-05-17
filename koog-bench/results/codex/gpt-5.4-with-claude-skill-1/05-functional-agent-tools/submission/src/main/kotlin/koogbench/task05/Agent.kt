package koogbench.task05

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.FunctionalAIAgent
import ai.koog.agents.core.agent.asAssistantMessageOrNull
import ai.koog.agents.core.agent.context.containsToolCalls
import ai.koog.agents.core.agent.context.executeMultipleTools
import ai.koog.agents.core.agent.context.extractToolCalls
import ai.koog.agents.core.agent.context.requestLLMMultiple
import ai.koog.agents.core.agent.context.sendMultipleToolResults
import ai.koog.agents.core.agent.functionalStrategy
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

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
private class NotebookTools(private val notebook: Notebook) {
    @Tool
    @LLMDescription("Add one note to the notebook using the content argument.")
    fun addNote(
        @LLMDescription("The note content to append to the notebook.")
        content: String,
    ): String {
        notebook.add(content)
        return "Added note: $content"
    }

    @Tool
    @LLMDescription("List every note currently stored in the notebook.")
    fun listNotes(): String = formatNotes(notebook.list(), emptyMessage = "No notes stored.")

    @Tool
    @LLMDescription("Search notebook notes by case-insensitive substring match.")
    fun searchNotes(
        @LLMDescription("Substring to search for in notebook notes.")
        query: String,
    ): String = formatNotes(
        notebook.search(query),
        emptyMessage = "No notes matched \"$query\".",
    )

    @Tool
    @LLMDescription("Clear all notes from the notebook.")
    fun clearNotes(): String {
        notebook.clear()
        return "Cleared all notes."
    }

    private fun formatNotes(notes: List<String>, emptyMessage: String): String {
        if (notes.isEmpty()) return emptyMessage
        return notes.joinToString(
            separator = "\n",
            prefix = "Notes:\n",
        ) { "- $it" }
    }
}

fun buildAgent(
    executor: PromptExecutor,
    notebook: Notebook,
    installExtraFeatures: FunctionalAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val tools = NotebookTools(notebook)
    val toolRegistry = ToolRegistry {
        tool(tools::addNote)
        tool(tools::listNotes)
        tool(tools::searchNotes)
        tool(tools::clearNotes)
    }

    val strategy = functionalStrategy<String, String>("notebookAgent") { input ->
        var responses = requestLLMMultiple(input)

        while (responses.containsToolCalls()) {
            val pendingCalls = extractToolCalls(responses)
            val results = executeMultipleTools(pendingCalls)
            responses = sendMultipleToolResults(results)
        }

        responses
            .mapNotNull { it.asAssistantMessageOrNull()?.content?.trim() }
            .firstOrNull { it.isNotEmpty() }
            ?: ""
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        toolRegistry = toolRegistry,
        strategy = strategy,
        systemPrompt = """
            You manage the user's notebook.
            Use the available notebook tools whenever the user asks to add, list, search, or clear notes.
            If a request needs multiple steps, call tools in sequence and then answer with the resulting state.
        """.trimIndent(),
        installFeatures = {
            installExtraFeatures()
        },
    )
}
