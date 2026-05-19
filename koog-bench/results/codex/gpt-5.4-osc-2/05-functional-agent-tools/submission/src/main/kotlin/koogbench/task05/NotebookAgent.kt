package koogbench.task05

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.FunctionalAIAgent
import ai.koog.agents.core.agent.functionalStrategy
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.message.Message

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

@LLMDescription("Tools for managing a user's in-memory notebook.")
class NotebookTools(
    private val notebook: Notebook,
) : ToolSet {
    @Tool(customName = "addNote")
    @LLMDescription("Append a new note to the notebook.")
    fun addNote(
        @LLMDescription("The note content to store.")
        content: String,
    ): String {
        notebook.add(content)
        return "Added note."
    }

    @Tool(customName = "listNotes")
    @LLMDescription("List every note currently stored in the notebook.")
    fun listNotes(): String = formatNotes(notebook.list(), emptyLabel = "No notes.")

    @Tool(customName = "searchNotes")
    @LLMDescription("Search notebook notes for a case-insensitive text match.")
    fun searchNotes(
        @LLMDescription("The text to search for in the stored notes.")
        query: String,
    ): String = formatNotes(
        notebook.search(query),
        emptyLabel = "No matching notes.",
    )

    @Tool(customName = "clearNotes")
    @LLMDescription("Remove all notes from the notebook.")
    fun clearNotes(): String {
        notebook.clear()
        return "Cleared all notes."
    }

    private fun formatNotes(notes: List<String>, emptyLabel: String): String =
        if (notes.isEmpty()) {
            emptyLabel
        } else {
            notes.mapIndexed { index, note -> "${index + 1}. $note" }.joinToString("\n")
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

    val strategy = functionalStrategy<String, String>(name = "notebookAgentStrategy") { input ->
        var responses = requestLLMMultiple(input)

        while (responses.any { it is Message.Tool.Call }) {
            val toolCalls = responses.filterIsInstance<Message.Tool.Call>()
            val results = executeMultipleTools(toolCalls)
            responses = sendMultipleToolResults(results)
        }

        responses
            .filterIsInstance<Message.Assistant>()
            .joinToString("\n") { it.content }
            .ifBlank { "I could not complete that notebook request." }
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        toolRegistry = toolRegistry,
        strategy = strategy,
        systemPrompt =
            """
            You manage a small notebook for the user.
            Use the notebook tools whenever the user asks to add notes, list notes, search notes, or clear notes.
            You may call multiple tools in one run when the request requires it.
            Keep the final answer short, natural, and grounded in the actual tool results.
            Do not invent notebook contents.
            """.trimIndent(),
        maxIterations = 20,
        installFeatures = installExtraFeatures,
    )
}
