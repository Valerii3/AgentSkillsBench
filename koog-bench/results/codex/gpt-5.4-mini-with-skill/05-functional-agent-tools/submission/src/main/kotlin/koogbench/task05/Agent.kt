package koogbench.task05

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.FunctionalAIAgent
import ai.koog.agents.core.agent.functionalStrategy
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.message.Message
import kotlin.time.Clock

class Notebook {
    private val notes = mutableListOf<String>()

    fun add(note: String) {
        notes += note
    }

    fun list(): List<String> = notes.toList()

    fun search(query: String): List<String> {
        val needle = query.lowercase()
        return notes.filter { it.lowercase().contains(needle) }
    }

    fun clear() {
        notes.clear()
    }
}

@LLMDescription("Notebook tools")
class NotebookTools(
    private val notebook: Notebook,
) : ToolSet {
    @Tool
    @LLMDescription("Append a single note to the notebook")
    fun addNote(
        @LLMDescription("Note content") content: String,
    ): String {
        notebook.add(content)
        return "Added note."
    }

    @Tool
    @LLMDescription("List all notes currently stored")
    fun listNotes(): String =
        notebook.list().joinToString(separator = "\n").ifBlank { "Notebook is empty." }

    @Tool
    @LLMDescription("Search notes by substring, case-insensitive")
    fun searchNotes(
        @LLMDescription("Search query") query: String,
    ): String =
        notebook.search(query).joinToString(separator = "\n").ifBlank { "No matching notes." }

    @Tool
    @LLMDescription("Clear all notes from the notebook")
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
    val config = AIAgentConfig.withSystemPrompt(
        "You manage a notebook. Use the notebook tools when needed, " +
            "and keep the final answer concise and grounded in the notebook contents.",
        OpenAIModels.Chat.GPT4oMini,
        "notebook",
        50,
    )

    val toolRegistry = ToolRegistry {
        tools(NotebookTools(notebook))
    }

    return FunctionalAIAgent(
        promptExecutor = executor,
        agentConfig = config,
        strategy = functionalStrategy("notebook") { context, input ->
            var response: Message.Response = context.requestLLM(input)

            while (response is Message.Tool.Call) {
                val toolResult = context.executeTool(response)
                response = context.sendToolResult(toolResult)
            }

            when (response) {
                is Message.Assistant -> response.content
                is Message.Tool.Call -> response.content
                else -> response.toString()
            }
        },
        toolRegistry = toolRegistry,
        id = "notebook",
        clock = Clock.System,
        installFeatures = { context -> context.installExtraFeatures() },
    )
}
