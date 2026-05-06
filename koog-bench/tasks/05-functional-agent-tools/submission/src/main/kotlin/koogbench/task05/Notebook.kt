package koogbench.task05

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.FunctionalAIAgent
import ai.koog.agents.core.agent.FunctionalAgentBuilder
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.agent.context.containsToolCalls
import ai.koog.agents.core.agent.context.asAssistantMessageOrNull
import ai.koog.agents.core.agent.functionalStrategy
import ai.koog.agents.core.dsl.extension.extractToolCalls
import ai.koog.agents.core.dsl.extension.requestLLMMultiple
import ai.koog.agents.core.dsl.extension.sendMultipleToolResults
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLMCapability
import ai.koog.prompt.llm.LLModel
import ai.koog.prompt.llm.OpenAILLMProvider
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
private class NotebookTools(private val notebook: Notebook) : ToolSet {
    @Tool(customName = "addNote")
    @LLMDescription("Add a note to the notebook")
    fun addNote(
        @LLMDescription("The note content")
        content: String,
    ): String {
        notebook.add(content)
        return "Added note."
    }

    @Tool(customName = "listNotes")
    @LLMDescription("List the current notebook notes")
    fun listNotes(): String = formatNotes(notebook.list())

    @Tool(customName = "searchNotes")
    @LLMDescription("Search notebook notes by query")
    fun searchNotes(
        @LLMDescription("Text to search for")
        query: String,
    ): String = formatNotes(notebook.search(query), emptyMessage = "No matching notes.")

    @Tool(customName = "clearNotes")
    @LLMDescription("Clear all notes from the notebook")
    fun clearNotes(): String {
        notebook.clear()
        return "Notebook cleared."
    }

    private fun formatNotes(notes: List<String>, emptyMessage: String = "No notes.") =
        if (notes.isEmpty()) {
            emptyMessage
        } else {
            notes.mapIndexed { index, note -> "${index + 1}. $note" }.joinToString("\n")
        }
}

private const val NOTEBOOK_SYSTEM_PROMPT =
    "You manage a small in-memory notebook. Use the notebook tools to add, list, " +
        "search, and clear notes. If the user request needs more than one notebook " +
        "operation, call every needed tool before answering. Return a short natural-language response."

fun buildAgent(
    executor: PromptExecutor,
    notebook: Notebook,
    installExtraFeatures: FunctionalAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val model = LLModel(
        provider = OpenAILLMProvider,
        id = "gpt-4o-mini",
        capabilities = listOf(LLMCapability.Tools, LLMCapability.ToolChoice, LLMCapability.Completion),
    )
    val config = AIAgentConfig(
        prompt = prompt("task05-notebook") { system(NOTEBOOK_SYSTEM_PROMPT) },
        model = model,
        maxAgentIterations = 12,
    )
    val strategy = functionalStrategy<String, String>("task05Notebook") { input ->
        var responses = requestLLMMultiple(input)
        while (responses.containsToolCalls()) {
            val pendingCalls = extractToolCalls(responses)
            val results = executeMultipleTools(pendingCalls)
            responses = sendMultipleToolResults(results)
        }

        responses.lastNotNullOfOrNull { it.asAssistantMessageOrNull() }?.content?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: "Done."
    }
    val toolRegistry = ToolRegistry {
        tools(NotebookTools(notebook))
    }

    return FunctionalAgentBuilder(
        strategy = strategy,
        promptExecutor = executor,
        toolRegistry = toolRegistry,
        config = config,
        featureInstallers = mutableListOf(installExtraFeatures),
    ).build()
}
