package koogbench.task05

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.FunctionalAIAgent
import ai.koog.agents.core.agent.functionalStrategy
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.tools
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
    fun search(query: String): List<String> = notes.filter { note ->
        note.contains(query, ignoreCase = true)
    }

    @Synchronized
    fun clear() {
        notes.clear()
    }
}

@LLMDescription("Tools for managing a simple in-memory notebook.")
class NotebookTools(private val notebook: Notebook) : ToolSet {
    @Tool(customName = "addNote")
    @LLMDescription("Append a new note to the notebook.")
    fun addNote(
        @LLMDescription("The note content to store in the notebook.")
        content: String,
    ): String {
        notebook.add(content)
        return "Added note: $content"
    }

    @Tool(customName = "listNotes")
    @LLMDescription("List all current notes in the notebook.")
    fun listNotes(): String = renderNotes("Current notes", notebook.list())

    @Tool(customName = "searchNotes")
    @LLMDescription("Find notes whose text contains the query, case-insensitively.")
    fun searchNotes(
        @LLMDescription("The text to search for in stored notes.")
        query: String,
    ): String = renderNotes("Matching notes", notebook.search(query))

    @Tool(customName = "clearNotes")
    @LLMDescription("Remove every note from the notebook.")
    fun clearNotes(): String {
        notebook.clear()
        return "Cleared all notes."
    }

    private fun renderNotes(title: String, notes: List<String>): String {
        if (notes.isEmpty()) {
            return "$title: none."
        }

        return buildString {
            append(title)
            append(':')
            notes.forEachIndexed { index, note ->
                append('\n')
                append(index + 1)
                append(". ")
                append(note)
            }
        }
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

    val strategy = functionalStrategy<String, String>(name = "notebook-functional-agent") { input ->
        var responses = requestLLMMultiple(input)

        while (responses.containsToolCalls()) {
            val pendingCalls = extractToolCalls(responses)
            val results = executeMultipleTools(pendingCalls)
            responses = sendMultipleToolResults(results)
        }

        responses
            .filterIsInstance<Message.Assistant>()
            .map { it.content.trim() }
            .firstOrNull { it.isNotEmpty() }
            ?: "I couldn't complete that notebook request."
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        toolRegistry = toolRegistry,
        strategy = strategy,
        systemPrompt =
            """
            You manage a small in-memory notebook.
            Use notebook tools for notebook operations instead of pretending results.
            Available operations are adding notes, listing notes, searching notes, and clearing notes.
            Use as many tool calls as needed to satisfy the request.
            Return a short natural-language answer grounded in the tool results.
            """.trimIndent(),
        maxIterations = 20,
        installFeatures = installExtraFeatures,
    )
}
