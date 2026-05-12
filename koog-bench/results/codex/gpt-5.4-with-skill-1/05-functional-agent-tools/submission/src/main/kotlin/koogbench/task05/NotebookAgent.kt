package koogbench.task05

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.FunctionalAIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.tools
import ai.koog.agents.ext.agent.chatAgentStrategy
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

class Notebook {
    private val notes = mutableListOf<String>()

    fun add(note: String) {
        notes += note
    }

    fun list(): List<String> = notes.toList()

    fun search(query: String): List<String> {
        val loweredQuery = query.lowercase()
        return notes.filter { note -> note.lowercase().contains(loweredQuery) }
    }

    fun clear() {
        notes.clear()
    }
}

@LLMDescription("Tools for managing an in-memory notebook.")
private class NotebookTools(
    private val notebook: Notebook,
) : ToolSet {

    @Tool(customName = "addNote")
    @LLMDescription("Append a new note to the notebook.")
    fun addNote(
        @LLMDescription("The note text to add to the notebook.") content: String,
    ): String {
        notebook.add(content)
        return "Added note."
    }

    @Tool(customName = "listNotes")
    @LLMDescription("List every note currently stored in the notebook.")
    fun listNotes(): String = formatNotes(
        heading = "Current notes",
        notes = notebook.list(),
    )

    @Tool(customName = "searchNotes")
    @LLMDescription("Search notebook notes for a case-insensitive text match.")
    fun searchNotes(
        @LLMDescription("The text to search for in notebook notes.") query: String,
    ): String = formatNotes(
        heading = "Matching notes",
        notes = notebook.search(query),
    )

    @Tool(customName = "clearNotes")
    @LLMDescription("Remove all notes from the notebook.")
    fun clearNotes(): String {
        notebook.clear()
        return "Cleared all notes."
    }

    private fun formatNotes(heading: String, notes: List<String>): String {
        if (notes.isEmpty()) {
            return "$heading: none."
        }

        val body = notes.mapIndexed { index, note -> "${index + 1}. $note" }
            .joinToString(separator = "\n")
        return "$heading:\n$body"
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

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = chatAgentStrategy(),
        toolRegistry = toolRegistry,
        systemPrompt = """
            You manage a small notebook for the user.
            Use the notebook tools for every notebook operation.
            Available tools are addNote, listNotes, searchNotes, and clearNotes.
            Use as many tool calls as needed to complete the request.
            After using tools, answer briefly in natural language.
        """.trimIndent(),
        maxIterations = 20,
        installFeatures = {
            installFunctionalFeatures(this, installExtraFeatures)
        },
    )
}

@Suppress("UNCHECKED_CAST")
private fun installFunctionalFeatures(
    featureContext: Any,
    installExtraFeatures: FunctionalAIAgent.FeatureContext.() -> Unit,
) {
    val installer = installExtraFeatures as Any.() -> Unit
    installer(featureContext)
}
