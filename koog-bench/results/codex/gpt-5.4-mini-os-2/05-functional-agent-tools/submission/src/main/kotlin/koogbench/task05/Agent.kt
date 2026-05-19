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

@LLMDescription("Tools for managing an in-memory notebook")
class NotebookTools(private val notebook: Notebook) : ToolSet {
    @Tool(customName = "addNote")
    @LLMDescription("Appends a note to the notebook and returns a confirmation.")
    fun addNote(
        @LLMDescription("The content of the note to append")
        content: String,
    ): String {
        notebook.add(content)
        return "Added note: $content"
    }

    @Tool(customName = "listNotes")
    @LLMDescription("Returns all notes currently stored in the notebook.")
    fun listNotes(): String {
        val notes = notebook.list()
        return if (notes.isEmpty()) {
            "Notebook is empty."
        } else {
            notes.joinToString(separator = "\n") { "- $it" }
        }
    }

    @Tool(customName = "searchNotes")
    @LLMDescription("Returns notes that contain the given query, case-insensitively.")
    fun searchNotes(
        @LLMDescription("The substring to search for")
        query: String,
    ): String {
        val matches = notebook.search(query)
        return if (matches.isEmpty()) {
            "No notes matched \"$query\"."
        } else {
            matches.joinToString(separator = "\n") { "- $it" }
        }
    }

    @Tool(customName = "clearNotes")
    @LLMDescription("Clears all notes from the notebook and returns a confirmation.")
    fun clearNotes(): String {
        notebook.clear()
        return "Cleared all notes."
    }
}

private fun List<Message.Response>.assistantText(): String =
    filterIsInstance<Message.Assistant>()
        .joinToString(separator = "\n") { it.content }
        .trim()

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

        while (responses.any { it is Message.Tool.Call }) {
            val toolCalls = responses.filterIsInstance<Message.Tool.Call>()
            val results = executeMultipleTools(toolCalls, parallelTools = false)
            responses = sendMultipleToolResults(results)
        }

        responses.assistantText()
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        toolRegistry = toolRegistry,
        strategy = strategy,
        systemPrompt = "You manage an in-memory notebook. Use the notebook tools when needed, then return a plain assistant message with the result.",
        installFeatures = {
            installExtraFeatures()
        },
    )
}
