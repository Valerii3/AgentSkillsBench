package koogbench.task05

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.FunctionalAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.agent.functionalStrategy
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.tools
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.message.Message

private const val SYSTEM_PROMPT = """
You manage a user's in-memory notebook.
Use the notebook tools for notebook operations instead of inventing results.
You may call multiple notebook tools in sequence when a request needs more than one step.
Available tools:
- addNote(content): append a note
- listNotes(): list all notes
- searchNotes(query): find notes containing a query
- clearNotes(): remove every note
After using tools, respond with a short natural-language answer.
"""

private const val FALLBACK_RESPONSE = "I couldn't complete the notebook request."
private const val ITERATION_LIMIT_RESPONSE =
    "I couldn't finish the notebook request within the tool-call limit."

class Notebook {
    private val notes = mutableListOf<String>()

    @Synchronized
    fun add(note: String) {
        notes.add(note)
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

fun buildAgent(
    executor: PromptExecutor,
    notebook: Notebook,
    installExtraFeatures: FunctionalAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tools(NotebookTools(notebook))
    }

    val strategy = functionalStrategy<String, String>(name = "notebookFunctionalLoop") { input ->
        var responses = requestLLMMultiple(input)
        var iterations = 0

        while (iterations < config.maxAgentIterations) {
            val toolCalls = extractToolCalls(responses)
            if (toolCalls.isEmpty()) {
                return@functionalStrategy responses.lastAssistantContentOrNull() ?: FALLBACK_RESPONSE
            }

            val results = executeMultipleTools(toolCalls, parallelTools = false)
            responses = sendMultipleToolResults(results)
            iterations += 1
        }

        responses.lastAssistantContentOrNull() ?: ITERATION_LIMIT_RESPONSE
    }

    val agentConfig = AIAgentConfig.withSystemPrompt(
        prompt = SYSTEM_PROMPT.trimIndent(),
        maxAgentIterations = 20,
    )

    val agent: AIAgent<String, String> = AIAgent(
        promptExecutor = executor,
        agentConfig = agentConfig,
        strategy = strategy,
        toolRegistry = toolRegistry,
        installFeatures = installExtraFeatures,
    )

    return agent
}

@LLMDescription("Notebook tools for storing, listing, searching, and clearing notes.")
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
    fun listNotes(): String = formatNotes(
        notes = notebook.list(),
        emptyMessage = "No notes.",
    )

    @Tool(customName = "searchNotes")
    @LLMDescription("Find notes containing the query, ignoring case.")
    fun searchNotes(
        @LLMDescription("The text to search for in stored notes.")
        query: String,
    ): String = formatNotes(
        notes = notebook.search(query),
        emptyMessage = "No matching notes.",
    )

    @Tool(customName = "clearNotes")
    @LLMDescription("Remove every note from the notebook.")
    fun clearNotes(): String {
        notebook.clear()
        return "Cleared all notes."
    }
}

private fun List<Message.Response>.lastAssistantContentOrNull(): String? =
    asReversed()
        .filterIsInstance<Message.Assistant>()
        .map { it.content.trim() }
        .firstOrNull { it.isNotEmpty() }

private fun formatNotes(notes: List<String>, emptyMessage: String): String {
    if (notes.isEmpty()) {
        return emptyMessage
    }

    return notes.mapIndexed { index, note -> "${index + 1}. $note" }.joinToString("\n")
}
