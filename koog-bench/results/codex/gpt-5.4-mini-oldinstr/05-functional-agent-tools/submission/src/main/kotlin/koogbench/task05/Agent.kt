package koogbench.task05

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.AIAgentFunctionalStrategy
import ai.koog.agents.core.agent.FunctionalAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.environment.ReceivedToolResult
import ai.koog.agents.core.tools.ToolRegistry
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

private class NotebookToolAdapter(private val notebook: Notebook) {
    fun addNote(content: String): String {
        notebook.add(content)
        return "Added note: $content"
    }

    fun listNotes(): String {
        val notes = notebook.list()
        return if (notes.isEmpty()) {
            "No notes stored."
        } else {
            notes.joinToString(separator = "\n") { note -> "- $note" }
        }
    }

    fun searchNotes(query: String): String {
        val notes = notebook.search(query)
        return if (notes.isEmpty()) {
            "No matching notes."
        } else {
            notes.joinToString(separator = "\n") { note -> "- $note" }
        }
    }

    fun clearNotes(): String {
        notebook.clear()
        return "Cleared all notes."
    }
}

private fun buildToolRegistry(notebook: Notebook): ToolRegistry {
    val adapter = NotebookToolAdapter(notebook)
    return ToolRegistry.builder()
        .tool(NotebookToolAdapter::addNote, adapter, "addNote", "Append a single note to the notebook.")
        .tool(NotebookToolAdapter::listNotes, adapter, "listNotes", "List all notes currently stored.")
        .tool(NotebookToolAdapter::searchNotes, adapter, "searchNotes", "Search notes by substring, case-insensitive.")
        .tool(NotebookToolAdapter::clearNotes, adapter, "clearNotes", "Remove all notes from the notebook.")
        .build()
}

private val notebookSystemPrompt = """
    You manage a small in-memory notebook.
    Use tools when the user asks to add, list, search, or clear notes.
    Keep answers concise and reflect the notebook state accurately.
""".trimIndent()

fun buildAgent(
    executor: PromptExecutor,
    notebook: Notebook,
    installExtraFeatures: FunctionalAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val config = AIAgentConfig.withSystemPrompt(
        notebookSystemPrompt,
        OpenAIModels.Chat.GPT4oMini,
        "notebook-agent",
        20,
    )
    val tools = buildToolRegistry(notebook)

    val strategy = object : AIAgentFunctionalStrategy<String, String> {
        override val name: String = "notebook-functional-agent"

        override suspend fun execute(context: ai.koog.agents.core.agent.context.AIAgentFunctionalContext, input: String): String {
            var response: Message.Response = context.requestLLM(input)
            while (response is Message.Tool.Call) {
                val toolResult: ReceivedToolResult = context.executeTool(response)
                response = context.sendToolResult(toolResult)
            }
            return response.content
        }
    }

    return FunctionalAIAgent(
        executor,
        config,
        strategy,
        tools,
        "notebook-agent",
        Clock.System,
        { featureContext -> installExtraFeatures(featureContext) },
    )
}
