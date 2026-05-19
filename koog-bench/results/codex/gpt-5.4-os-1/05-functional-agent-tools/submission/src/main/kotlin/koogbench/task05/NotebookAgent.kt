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
import ai.koog.prompt.message.MessagePart

class Notebook {
    private val notes = mutableListOf<String>()

    fun add(note: String) {
        notes += note
    }

    fun list(): List<String> = notes.toList()

    fun search(query: String): List<String> {
        return notes.filter { it.contains(query, ignoreCase = true) }
    }

    fun clear() {
        notes.clear()
    }
}

@LLMDescription("Tools for managing an in-memory notebook")
public class NotebookTools(private val notebook: Notebook) : ToolSet {
    @Tool(customName = "addNote")
    @LLMDescription("Append a note to the notebook")
    fun addNote(
        @LLMDescription("The note content to append to the notebook")
        content: String,
    ): String {
        notebook.add(content)
        return "Added note: $content"
    }

    @Tool(customName = "listNotes")
    @LLMDescription("List all current notebook notes")
    fun listNotes(): String = formatNotes(notebook.list())

    @Tool(customName = "searchNotes")
    @LLMDescription("Search notebook notes for a case-insensitive query")
    fun searchNotes(
        @LLMDescription("The case-insensitive query to search for in notebook notes")
        query: String,
    ): String = formatNotes(notebook.search(query))

    @Tool(customName = "clearNotes")
    @LLMDescription("Clear all notes from the notebook")
    fun clearNotes(): String {
        notebook.clear()
        return "Cleared all notes."
    }

    private fun formatNotes(notes: List<String>): String {
        if (notes.isEmpty()) {
            return "No notes."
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
        tools(NotebookTools(notebook))
    }

    val strategy = functionalStrategy<String, String> { input ->
        var responses = requestLLMMultiple(input)

        while (containsToolCalls(responses)) {
            val pendingCalls = extractToolCalls(responses)
            val results = executeMultipleTools(pendingCalls)
            responses = sendMultipleToolResults(results)
        }

        responses
            .flatMap { response -> response.parts.filterIsInstance<MessagePart.Text>() }
            .joinToString("\n") { part -> part.text }
            .ifBlank { "Done." }
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        toolRegistry = toolRegistry,
        strategy = strategy,
        systemPrompt = """
            You manage a small notebook for the user.
            Use the notebook tools for every notebook read or write.
            You may call multiple tools in one run when needed.
            Keep the final answer short and natural.
        """.trimIndent(),
        maxIterations = 12,
    ) {
        installExtraFeatures()
    }
}
