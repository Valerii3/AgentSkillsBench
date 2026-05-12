package koogbench.task05

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.FunctionalAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.nodeExecuteTool
import ai.koog.agents.core.dsl.extension.nodeLLMRequest
import ai.koog.agents.core.dsl.extension.nodeLLMSendToolResult
import ai.koog.agents.core.dsl.extension.onAssistantMessage
import ai.koog.agents.core.dsl.extension.onToolCall
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.tools
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

private const val SYSTEM_PROMPT = """
You manage a small notebook for the user.

Use the notebook tools for every notebook operation.
When the request needs more than one operation, call tools sequentially until the task is complete.
Keep the final answer short, direct, and grounded in the tool results.
"""

class Notebook {
    private val notes = mutableListOf<String>()

    @Synchronized
    fun add(note: String) {
        notes += note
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

@LLMDescription("Notebook tools for adding, listing, searching, and clearing notes.")
private class NotebookTools(
    private val notebook: Notebook,
) : ToolSet {
    @Tool(customName = "addNote")
    @LLMDescription("Append a new note to the notebook.")
    fun addNote(
        @LLMDescription("The note content to add.") content: String,
    ): String {
        notebook.add(content)
        return "Added note: $content"
    }

    @Tool(customName = "listNotes")
    @LLMDescription("List all current notes in the notebook.")
    fun listNotes(): String = formatNotes(notebook.list(), emptyMessage = "No notes.")

    @Tool(customName = "searchNotes")
    @LLMDescription("Find notes containing the query string, case-insensitively.")
    fun searchNotes(
        @LLMDescription("The text to search for.") query: String,
    ): String = formatNotes(notebook.search(query), emptyMessage = "No matching notes.")

    @Tool(customName = "clearNotes")
    @LLMDescription("Remove every note from the notebook.")
    fun clearNotes(): String {
        notebook.clear()
        return "Cleared all notes."
    }
}

fun buildAgent(
    executor: PromptExecutor,
    notebook: Notebook,
    installExtraFeatures: FunctionalAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val config = AIAgentConfig(
        prompt = prompt("task05-notebook-agent") {
            system(SYSTEM_PROMPT.trim())
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 20,
    )

    val toolRegistry = ToolRegistry {
        tools(NotebookTools(notebook))
    }

    val notebookStrategy = strategy<String, String>("task05-notebook-tool-loop") {
        val request by nodeLLMRequest(name = "request")
        val executeTool by nodeExecuteTool(name = "executeTool")
        val sendToolResult by nodeLLMSendToolResult(name = "sendToolResult")

        edge(nodeStart forwardTo request)
        edge(request forwardTo nodeFinish onAssistantMessage { true })
        edge(request forwardTo executeTool onToolCall { true })
        edge(executeTool forwardTo sendToolResult)
        edge(sendToolResult forwardTo nodeFinish onAssistantMessage { true })
        edge(sendToolResult forwardTo executeTool onToolCall { true })
    }

    return AIAgent(
        promptExecutor = executor,
        agentConfig = config,
        strategy = notebookStrategy,
        toolRegistry = toolRegistry,
        installFeatures = adaptInstallFeatures(installExtraFeatures),
    )
}

@Suppress("UNCHECKED_CAST")
private fun adaptInstallFeatures(
    installExtraFeatures: FunctionalAIAgent.FeatureContext.() -> Unit,
): AIAgent.FeatureContext.() -> Unit =
    installExtraFeatures as AIAgent.FeatureContext.() -> Unit

private fun formatNotes(notes: List<String>, emptyMessage: String): String =
    if (notes.isEmpty()) {
        emptyMessage
    } else {
        notes.mapIndexed { index, note -> "${index + 1}. $note" }.joinToString(separator = "\n")
    }
