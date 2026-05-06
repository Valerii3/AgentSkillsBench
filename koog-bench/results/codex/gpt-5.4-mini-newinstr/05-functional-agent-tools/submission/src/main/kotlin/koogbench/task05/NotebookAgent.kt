package koogbench.task05

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.FunctionalAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.agent.functionalStrategy
import ai.koog.agents.core.tools.ToolRegistryBuilder
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLModel
import ai.koog.prompt.message.Message
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import kotlin.time.Clock

public class Notebook {
    private val notes = mutableListOf<String>()

    public fun add(note: String) {
        notes += note
    }

    public fun list(): List<String> = notes.toList()

    public fun search(query: String): List<String> =
        notes.filter { it.contains(query, ignoreCase = true) }

    public fun clear() {
        notes.clear()
    }
}

private const val SYSTEM_PROMPT = """
You manage a small in-memory notebook.
Use the notebook tools for every add, list, search, or clear request.
If the user asks for multiple notebook actions, perform them one at a time and keep using tools until all requested actions are complete.
Return a short natural-language answer after the final tool result.
"""

private class NotebookTools(private val notebook: Notebook) {
    fun addNote(content: String): String {
        notebook.add(content)
        return "Added note."
    }

    fun listNotes(): String = formatNotes(notebook.list(), "No notes.")

    fun searchNotes(query: String): String = formatNotes(notebook.search(query), "No matching notes.")

    fun clearNotes(): String {
        notebook.clear()
        return "Notebook cleared."
    }

    private fun formatNotes(notes: List<String>, emptyMessage: String): String {
        if (notes.isEmpty()) return emptyMessage
        return notes.mapIndexed { index, note -> "${index + 1}. $note" }.joinToString("\n")
    }
}

private class DirectExecutorService : AbstractExecutorService() {
    private val shutdown = java.util.concurrent.atomic.AtomicBoolean(false)

    override fun shutdown() {
        shutdown.set(true)
    }

    override fun shutdownNow(): MutableList<Runnable> {
        shutdown.set(true)
        return mutableListOf()
    }

    override fun isShutdown(): Boolean = shutdown.get()

    override fun isTerminated(): Boolean = shutdown.get()

    override fun awaitTermination(timeout: Long, unit: TimeUnit): Boolean = true

    override fun execute(command: Runnable) {
        if (shutdown.get()) {
            throw RejectedExecutionException("Executor is shut down")
        }
        command.run()
    }
}

public fun buildAgent(
    executor: PromptExecutor,
    notebook: Notebook,
    installExtraFeatures: FunctionalAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val model: LLModel = executor.models().firstOrNull()
        ?: error("PromptExecutor must expose at least one model")

    val taskTools = NotebookTools(notebook)
    val toolRegistry = ToolRegistryBuilder()
        .tool(NotebookTools::addNote, taskTools, "addNote", "Append a note to the notebook.")
        .tool(NotebookTools::listNotes, taskTools, "listNotes", "List all notes in the notebook.")
        .tool(NotebookTools::searchNotes, taskTools, "searchNotes", "Search notes containing a query.")
        .tool(NotebookTools::clearNotes, taskTools, "clearNotes", "Clear every note from the notebook.")
        .build()

    val directExecutor = DirectExecutorService()
    val config = AIAgentConfig(
        prompt("task05-notebook") {
            system(SYSTEM_PROMPT)
        },
        model,
        20,
        directExecutor,
        directExecutor,
    )

    val strategy = functionalStrategy<String, String>("task05-notebook") { context, input ->
        var response: Message.Response = context.requestLLMOnlyCallingTools(input)

        while (true) {
            response = when (response) {
                is Message.Tool.Call -> {
                    val toolResult = context.executeTool(response)
                    context.sendToolResult(toolResult)
                }

                is Message.Assistant -> return@functionalStrategy response.content.trim().ifBlank { "Done." }
                else -> return@functionalStrategy response.content.trim().ifBlank { "Done." }
            }
        }
    }

    return FunctionalAIAgent(
        executor,
        config,
        strategy,
        toolRegistry,
        "task05-notebook",
        Clock.System,
        installExtraFeatures,
    )
}
