package koogbench.task05

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.FunctionalAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.agent.functionalStrategy
import ai.koog.agents.core.tools.SimpleTool
import ai.koog.agents.core.tools.ToolArgs
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.message.Message
import ai.koog.serialization.typeToken
import kotlinx.serialization.Serializable

private const val SYSTEM_PROMPT = """
You manage a notebook for the user.

Available tools:
- addNote(content): append a note.
- listNotes(): show all current notes.
- searchNotes(query): find notes containing the query.
- clearNotes(): remove every note.

Rules:
- Use the tools for every notebook operation instead of inventing notebook state.
- You may call multiple tools in sequence when the request requires it.
- After tool use is complete, return a short natural language answer.
- If the notebook is empty or a search has no matches, say so briefly.
"""

@Serializable
private data class AddNoteArgs(val content: String)

@Serializable
private data class SearchNotesArgs(val query: String)

private class AddNoteTool(private val notebook: Notebook) :
    SimpleTool<AddNoteArgs>(
        argsType = typeToken<AddNoteArgs>(),
        name = "addNote",
        description = "Append a note to the notebook."
    ) {
    override suspend fun execute(args: AddNoteArgs): String {
        notebook.add(args.content)
        return "Added note."
    }
}

private class ListNotesTool(private val notebook: Notebook) :
    SimpleTool<ToolArgs.Empty>(
        argsType = typeToken<ToolArgs.Empty>(),
        name = "listNotes",
        description = "List all notebook notes."
    ) {
    override suspend fun execute(args: ToolArgs.Empty): String {
        return renderNotes(notebook.list(), emptyMessage = "Notebook is empty.")
    }
}

private class SearchNotesTool(private val notebook: Notebook) :
    SimpleTool<SearchNotesArgs>(
        argsType = typeToken<SearchNotesArgs>(),
        name = "searchNotes",
        description = "Find notes containing a query, case-insensitively."
    ) {
    override suspend fun execute(args: SearchNotesArgs): String {
        return renderNotes(
            notebook.search(args.query),
            emptyMessage = "No matching notes found."
        )
    }
}

private class ClearNotesTool(private val notebook: Notebook) :
    SimpleTool<ToolArgs.Empty>(
        argsType = typeToken<ToolArgs.Empty>(),
        name = "clearNotes",
        description = "Clear every note from the notebook."
    ) {
    override suspend fun execute(args: ToolArgs.Empty): String {
        notebook.clear()
        return "Cleared notebook."
    }
}

fun buildAgent(
    executor: PromptExecutor,
    notebook: Notebook,
    installExtraFeatures: FunctionalAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tool(AddNoteTool(notebook))
        tool(ListNotesTool(notebook))
        tool(SearchNotesTool(notebook))
        tool(ClearNotesTool(notebook))
    }

    val config = AIAgentConfig.withSystemPrompt(
        prompt = SYSTEM_PROMPT.trimIndent(),
        llm = OpenAIModels.Chat.GPT4oMini,
        id = "koogbench-task05",
        maxAgentIterations = 12,
    )

    return AIAgent(
        promptExecutor = executor,
        agentConfig = config,
        strategy = functionalStrategy("notebookFunctionalLoop") { input ->
            var responses = requestLLMMultiple(input)

            repeat(config.maxAgentIterations) {
                val toolCalls = extractToolCalls(responses)
                if (toolCalls.isNotEmpty()) {
                    val toolResults = executeMultipleTools(toolCalls, parallelTools = false)
                    responses = sendMultipleToolResults(toolResults)
                    return@repeat
                }

                val assistantMessages = responses.filterIsInstance<Message.Assistant>()
                if (assistantMessages.isNotEmpty()) {
                    return@functionalStrategy assistantMessages
                        .joinToString(separator = "\n") { it.content.trim() }
                        .trim()
                        .ifEmpty { "Done." }
                }

                val fallback = responses.joinToString(separator = "\n") { it.content.trim() }.trim()
                if (fallback.isNotEmpty()) {
                    return@functionalStrategy fallback
                }
            }

            "I couldn't complete the notebook request."
        },
        toolRegistry = toolRegistry,
        installFeatures = installExtraFeatures,
    )
}

private fun renderNotes(notes: List<String>, emptyMessage: String): String {
    if (notes.isEmpty()) {
        return emptyMessage
    }

    return notes.mapIndexed { index, note -> "${index + 1}. $note" }.joinToString(separator = "\n")
}
