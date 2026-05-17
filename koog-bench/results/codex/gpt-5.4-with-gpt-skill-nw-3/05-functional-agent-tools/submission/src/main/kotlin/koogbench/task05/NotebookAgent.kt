package koogbench.task05

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.FunctionalAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.agent.functionalStrategy
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

class Notebook {
    private val notes = mutableListOf<String>()

    @Synchronized
    fun add(note: String) {
        notes += note
    }

    @Synchronized
    fun list(): List<String> = notes.toList()

    @Synchronized
    fun search(query: String): List<String> {
        val needle = query.lowercase()
        return notes.filter { it.lowercase().contains(needle) }
    }

    @Synchronized
    fun clear() {
        notes.clear()
    }
}

@LLMDescription("Tools for managing an in-memory notebook of short user notes.")
class NotebookTools(private val notebook: Notebook) : ToolSet {
    @Tool(customName = "addNote")
    @LLMDescription("Append one note to the notebook.")
    fun addNote(
        @LLMDescription("The note content to append to the notebook.")
        content: String,
    ): String {
        notebook.add(content)
        return "Added note."
    }

    @Tool(customName = "listNotes")
    @LLMDescription("List all notes currently stored in the notebook.")
    fun listNotes(): String = renderNotes(notebook.list(), emptyMessage = "No notes.")

    @Tool(customName = "searchNotes")
    @LLMDescription("Find notes whose text contains the query, ignoring case.")
    fun searchNotes(
        @LLMDescription("The search text to match against notebook notes.")
        query: String,
    ): String = renderNotes(notebook.search(query), emptyMessage = "No matching notes.")

    @Tool(customName = "clearNotes")
    @LLMDescription("Remove every note from the notebook.")
    fun clearNotes(): String {
        notebook.clear()
        return "Cleared all notes."
    }

    private fun renderNotes(notes: List<String>, emptyMessage: String): String =
        if (notes.isEmpty()) {
            emptyMessage
        } else {
            notes.mapIndexed { index, note -> "${index + 1}. $note" }.joinToString("\n")
        }
}

fun buildAgent(
    executor: PromptExecutor,
    notebook: Notebook,
    installExtraFeatures: FunctionalAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val notebookTools = NotebookTools(notebook)
    val toolRegistry = ToolRegistry {
        tool(notebookTools::addNote)
        tool(notebookTools::listNotes)
        tool(notebookTools::searchNotes)
        tool(notebookTools::clearNotes)
    }

    val systemPrompt = """
        You manage a small in-memory notebook for the user.
        Use notebook tools to perform notebook operations instead of pretending results.
        Available actions are adding notes, listing notes, searching notes, and clearing notes.
        If the request needs multiple notebook operations, call tools in sequence until the work is done.
        Return a short natural-language answer based on the tool results.
    """.trimIndent()

    val agentConfig = AIAgentConfig(
        prompt = prompt("task05-notebook-agent") {
            system(systemPrompt)
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 12,
    )

    val strategy = functionalStrategy<String, String>("notebookFunctionalStrategy") { input ->
        var responses = requestLLMMultiple(input)

        while (responses.containsToolCalls()) {
            val pendingCalls = extractToolCalls(responses)
            val results = executeMultipleTools(pendingCalls)
            responses = sendMultipleToolResults(results)
        }

        responses.single().asAssistantMessage().content
    }

    return FunctionalAIAgent(
        promptExecutor = executor,
        agentConfig = agentConfig,
        strategy = strategy,
        toolRegistry = toolRegistry,
        installFeatures = installExtraFeatures,
    )
}
