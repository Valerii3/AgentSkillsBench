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
import ai.koog.prompt.message.asAssistantMessage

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
class NotebookTools(private val notebook: Notebook) : ToolSet {
    @Tool("addNote")
    @LLMDescription("Add a note to the notebook. Use when the user asks to store new note content.")
    fun addNote(
        @LLMDescription("The note content to append to the notebook.")
        content: String,
    ): String {
        notebook.add(content)
        return "Added note."
    }

    @Tool("listNotes")
    @LLMDescription("List all notes currently stored in the notebook.")
    fun listNotes(): String {
        val notes = notebook.list()
        return if (notes.isEmpty()) {
            "No notes yet."
        } else {
            notes.withIndex().joinToString(separator = "\n") { (index, note) ->
                "${index + 1}. $note"
            }
        }
    }

    @Tool("searchNotes")
    @LLMDescription("Search notebook notes for text that matches the given query case-insensitively.")
    fun searchNotes(
        @LLMDescription("The query to search for in the notebook.")
        query: String,
    ): String {
        val matches = notebook.search(query)
        return if (matches.isEmpty()) {
            "No matching notes."
        } else {
            matches.withIndex().joinToString(separator = "\n") { (index, note) ->
                "${index + 1}. $note"
            }
        }
    }

    @Tool("clearNotes")
    @LLMDescription("Remove all notes from the notebook.")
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

        while (responses.containsToolCalls()) {
            val toolCalls = extractToolCalls(responses)
            val results = executeMultipleTools(toolCalls)
            responses = sendMultipleToolResults(results)
        }

        responses.single().asAssistantMessage().content.trim()
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = strategy,
        toolRegistry = toolRegistry,
        systemPrompt = "You manage a user's in-memory notebook. Use the notebook tools for add, list, search, and clear requests. Reply briefly and naturally.",
        maxIterations = 20,
        installFeatures = installExtraFeatures,
    )
}
