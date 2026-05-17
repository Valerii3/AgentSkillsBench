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
import java.util.Locale

class Notebook {
    private val notes = mutableListOf<String>()

    fun add(note: String) {
        notes += note
    }

    fun list(): List<String> = notes.toList()

    fun search(query: String): List<String> {
        val needle = query.lowercase(Locale.ROOT)
        return notes.filter { it.lowercase(Locale.ROOT).contains(needle) }
    }

    fun clear() {
        notes.clear()
    }
}

fun buildAgent(
    executor: PromptExecutor,
    notebook: Notebook,
    installExtraFeatures: FunctionalAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tools(NotebookTools(notebook).asTools())
    }

    val strategy = functionalStrategy<String, String>("notebookFunctionalStrategy") { input ->
        var responses = requestLLMMultiple(input)

        while (responses.containsToolCalls()) {
            val toolCalls = extractToolCalls(responses)
            val results = executeMultipleTools(toolCalls)
            responses = sendMultipleToolResults(results)
        }

        val assistantMessages = responses.filterIsInstance<Message.Assistant>()
        require(assistantMessages.isNotEmpty()) {
            "Expected a final assistant message, but received: $responses"
        }

        assistantMessages.joinToString("\n") { it.content }
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        toolRegistry = toolRegistry,
        strategy = strategy,
        systemPrompt = """
            You manage the user's notebook.
            Use the notebook tools to inspect or change notebook state whenever needed.
            If a request needs multiple actions, call the tools in sequence until the task is complete.
            Reply only after you have finished all necessary tool calls.
        """.trimIndent(),
        maxIterations = 20,
        installFeatures = installExtraFeatures,
    )
}

@LLMDescription("Tools for managing a small in-memory notebook.")
private class NotebookTools(
    private val notebook: Notebook,
) : ToolSet {
    @Tool(customName = "addNote")
    @LLMDescription("Appends one note to the notebook.")
    fun addNote(
        @LLMDescription("The note content to append.")
        content: String,
    ): String {
        notebook.add(content)
        return "Added note."
    }

    @Tool(customName = "listNotes")
    @LLMDescription("Lists all notes currently stored in the notebook.")
    fun listNotes(): String = formatNotes(
        notes = notebook.list(),
        emptyMessage = "No notes stored.",
        title = "Notes"
    )

    @Tool(customName = "searchNotes")
    @LLMDescription("Finds notes containing the given query, ignoring case.")
    fun searchNotes(
        @LLMDescription("The substring to search for in stored notes.")
        query: String,
    ): String = formatNotes(
        notes = notebook.search(query),
        emptyMessage = "No matching notes found.",
        title = "Matching notes"
    )

    @Tool(customName = "clearNotes")
    @LLMDescription("Removes every note from the notebook.")
    fun clearNotes(): String {
        notebook.clear()
        return "Cleared all notes."
    }

    private fun formatNotes(notes: List<String>, emptyMessage: String, title: String): String {
        if (notes.isEmpty()) {
            return emptyMessage
        }

        return buildString {
            append(title)
            append(':')
            notes.forEachIndexed { index, note ->
                append("\n")
                append(index + 1)
                append(". ")
                append(note)
            }
        }
    }
}
