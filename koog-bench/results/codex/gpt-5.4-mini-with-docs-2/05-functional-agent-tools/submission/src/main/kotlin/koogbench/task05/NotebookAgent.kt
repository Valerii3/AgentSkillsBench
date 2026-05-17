package koogbench.task05

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.FunctionalAIAgent
import ai.koog.agents.core.agent.functionalStrategy
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.executor.clients.openai.OpenAIModels

class Notebook {
    private val notes = mutableListOf<String>()

    @Synchronized
    fun add(note: String) {
        notes.add(note)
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

@LLMDescription("Tools for managing an in-memory notebook.")
class NotebookTools(
    private val notebook: Notebook
) : ToolSet {
    @Tool(customName = "addNote")
    @LLMDescription("Appends a note to the notebook.")
    fun addNote(
        @LLMDescription("The note content to append.")
        content: String
    ): String {
        notebook.add(content)
        return "Added note."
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
    @LLMDescription("Searches notes for a query without mutating the notebook.")
    fun searchNotes(
        @LLMDescription("The search query.")
        query: String
    ): String {
        val notes = notebook.search(query)
        return if (notes.isEmpty()) {
            "No matching notes."
        } else {
            notes.joinToString(separator = "\n") { "- $it" }
        }
    }

    @Tool(customName = "clearNotes")
    @LLMDescription("Clears all notes from the notebook.")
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
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = """
            You manage a private in-memory notebook.
            Use the notebook tools for add, list, search, and clear requests.
            If a request needs more than one notebook operation, call the needed tools before replying.
            Keep the final response short and natural.
        """.trimIndent(),
        toolRegistry = toolRegistry,
        strategy = strategy,
    ) {
        installExtraFeatures()
    }
}
