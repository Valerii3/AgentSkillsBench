package koogbench.task05

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.FunctionalAIAgent
import ai.koog.agents.core.agent.functionalStrategy
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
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

@LLMDescription("Notebook tools for managing in-memory notes.")
class NotebookTools(private val notebook: Notebook) : ToolSet {
    @Tool(customName = "addNote")
    @LLMDescription("Append a note to the notebook.")
    fun addNote(
        @LLMDescription("The note content to append.")
        content: String
    ): String {
        notebook.add(content)
        return "Added note."
    }

    @Tool(customName = "listNotes")
    @LLMDescription("Return all notes currently in the notebook.")
    fun listNotes(): String {
        val items = notebook.list()
        return if (items.isEmpty()) {
            "Notebook is empty."
        } else {
            items.mapIndexed { index, note -> "${index + 1}. $note" }.joinToString("\n")
        }
    }

    @Tool(customName = "searchNotes")
    @LLMDescription("Search for notes that contain a query string, case-insensitively.")
    fun searchNotes(
        @LLMDescription("The search query to match against notes.")
        query: String
    ): String {
        val matches = notebook.search(query)
        return if (matches.isEmpty()) {
            "No matching notes."
        } else {
            matches.mapIndexed { index, note -> "${index + 1}. $note" }.joinToString("\n")
        }
    }

    @Tool(customName = "clearNotes")
    @LLMDescription("Remove all notes from the notebook.")
    fun clearNotes(): String {
        notebook.clear()
        return "Cleared notebook."
    }
}

fun buildAgent(
    executor: PromptExecutor,
    notebook: Notebook,
    installExtraFeatures: FunctionalAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val tools = ToolRegistry {
        tools(NotebookTools(notebook))
    }

    val strategy = functionalStrategy<String, String> { input ->
        var responses = requestLLMMultiple(input)
        while (responses.containsToolCalls()) {
            val pendingCalls = extractToolCalls(responses)
            val results = executeMultipleTools(pendingCalls)
            responses = sendMultipleToolResults(results)
        }

        val finalResponse = responses.singleOrNull()
        if (finalResponse is Message.Assistant) {
            finalResponse.content
        } else {
            ""
        }
    }

    return AIAgent(
        promptExecutor = executor,
        toolRegistry = tools,
        strategy = strategy,
        installFeatures = {
            installExtraFeatures()
        },
    )
}
