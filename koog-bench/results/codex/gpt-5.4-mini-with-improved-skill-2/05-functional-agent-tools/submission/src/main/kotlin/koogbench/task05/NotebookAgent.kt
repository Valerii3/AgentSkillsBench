package koogbench.task05

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.FunctionalAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.dsl.builder.functionalStrategy
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.tools
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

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

@LLMDescription("Tools for managing a small in-memory notebook.")
private class NotebookTools(
    private val notebook: Notebook,
) : ToolSet {
    @Tool(customName = "addNote")
    @LLMDescription("Add a note to the notebook and return a short confirmation.")
    fun addNote(
        @LLMDescription("The note content to append.") content: String,
    ): String {
        notebook.add(content)
        return "Added note: $content"
    }

    @Tool(customName = "listNotes")
    @LLMDescription("List all current notebook notes as text.")
    fun listNotes(): String {
        val current = notebook.list()
        return if (current.isEmpty()) {
            "No notes."
        } else {
            current.joinToString(separator = "\n")
        }
    }

    @Tool(customName = "searchNotes")
    @LLMDescription("Search notebook notes case-insensitively and return matching notes as text.")
    fun searchNotes(
        @LLMDescription("The query to search for.") query: String,
    ): String {
        val matches = notebook.search(query)
        return if (matches.isEmpty()) {
            "No matching notes."
        } else {
            matches.joinToString(separator = "\n")
        }
    }

    @Tool(customName = "clearNotes")
    @LLMDescription("Clear all notes from the notebook and return a short confirmation.")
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
        while (containsToolCalls(responses)) {
            val toolResults = executeMultipleTools(extractToolCalls(responses))
            responses = sendMultipleToolResults(toolResults)
        }
        responses.single().asAssistantMessage().content
    }

    val agentConfig = AIAgentConfig.withSystemPrompt(
        prompt = "You manage a small notebook. Use the notebook tools when the user asks to add, list, search, or clear notes. Keep replies short and natural.",
        llm = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 20,
    )

    return AIAgent(
        promptExecutor = executor,
        agentConfig = agentConfig,
        strategy = strategy,
        toolRegistry = toolRegistry,
    ) {
        installExtraFeatures()
    }
}
