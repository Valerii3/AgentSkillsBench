package koogbench.task05

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.FunctionalAIAgent
import ai.koog.agents.core.agent.functionalStrategy
import ai.koog.agents.core.agent.session.AIAgentLLMWriteSession
import ai.koog.agents.core.agent.session.callTool
import ai.koog.agents.core.environment.SafeTool
import ai.koog.agents.core.tools.SimpleTool
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.message.Message
import ai.koog.prompt.message.RequestMetaInfo
import ai.koog.serialization.typeToken
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json

class Notebook {
    private val notes = mutableListOf<String>()

    fun add(note: String) {
        notes += note
    }

    fun list(): List<String> = notes.toList()

    fun search(query: String): List<String> {
        val normalizedQuery = query.lowercase()
        return notes.filter { it.lowercase().contains(normalizedQuery) }
    }

    fun clear() {
        notes.clear()
    }
}

@Serializable
private data class AddNoteArgs(val content: String)

@Serializable
private data class SearchNotesArgs(val query: String)

@Serializable
private data class NoArgs(val ignored: String? = null)

private val toolArgsJson = Json {
    ignoreUnknownKeys = true
}

private class AddNoteTool(private val notebook: Notebook) : SimpleTool<AddNoteArgs>(
    argsType = typeToken<AddNoteArgs>(),
    name = "addNote",
    description = "Append one note to the notebook."
) {
    override suspend fun execute(args: AddNoteArgs): String {
        notebook.add(args.content)
        return "Added note."
    }
}

private class ListNotesTool(private val notebook: Notebook) : SimpleTool<NoArgs>(
    argsType = typeToken<NoArgs>(),
    name = "listNotes",
    description = "List all notes currently stored in the notebook."
) {
    override suspend fun execute(args: NoArgs): String {
        return formatNotes(
            notes = notebook.list(),
            emptyMessage = "No notes in the notebook."
        )
    }
}

private class SearchNotesTool(private val notebook: Notebook) : SimpleTool<SearchNotesArgs>(
    argsType = typeToken<SearchNotesArgs>(),
    name = "searchNotes",
    description = "Search notes by case-insensitive substring match."
) {
    override suspend fun execute(args: SearchNotesArgs): String {
        return formatNotes(
            notes = notebook.search(args.query),
            emptyMessage = "No matching notes."
        )
    }
}

private class ClearNotesTool(private val notebook: Notebook) : SimpleTool<NoArgs>(
    argsType = typeToken<NoArgs>(),
    name = "clearNotes",
    description = "Remove all notes from the notebook."
) {
    override suspend fun execute(args: NoArgs): String {
        notebook.clear()
        return "Cleared all notes."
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

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        toolRegistry = toolRegistry,
        maxIterations = 20,
        systemPrompt = """
            You manage the user's notebook.
            Use notebook tools when the user asks to add, list, search, or clear notes.
            Multiple tool calls may be necessary before you answer.
            After tool calls, reply with a plain assistant message that reflects the notebook state.
        """.trimIndent(),
        installFeatures = {
            installExtraFeatures()
        },
        strategy = functionalStrategy("notebook-functional-agent") { input ->
            llm.writeSession {
                appendPrompt { user(input) }

                var iteration = 0
                while (iteration < config.maxAgentIterations) {
                    iteration += 1

                    val responses = requestLLMMultiple()
                    val toolCalls = responses.filterIsInstance<Message.Tool.Call>()

                    if (toolCalls.isEmpty()) {
                        return@writeSession responses
                            .lastOrNull { it is Message.Assistant }
                            ?.content
                            ?: responses.lastOrNull { it !is Message.Reasoning }?.content.orEmpty()
                    }

                    for (toolCall in toolCalls) {
                        appendPrompt {
                            message(executeToolCall(toolCall))
                        }
                    }
                }

                error("Notebook agent exceeded ${config.maxAgentIterations} iterations.")
            }
        }
    )
}

private suspend fun AIAgentLLMWriteSession.executeToolCall(toolCall: Message.Tool.Call): Message.Tool.Result {
    val result = try {
        when (toolCall.tool) {
            "addNote" -> callTool("addNote", decodeArgs<AddNoteArgs>(toolCall.content))
            "listNotes" -> callTool("listNotes", decodeArgs<NoArgs>(toolCall.content))
            "searchNotes" -> callTool("searchNotes", decodeArgs<SearchNotesArgs>(toolCall.content))
            "clearNotes" -> callTool("clearNotes", decodeArgs<NoArgs>(toolCall.content))
            else -> SafeTool.Result.Failure("Unknown tool: ${toolCall.tool}")
        }
    } catch (error: Exception) {
        SafeTool.Result.Failure("Tool ${toolCall.tool} failed: ${error.message ?: "unknown error"}")
    }

    return when (result) {
        is SafeTool.Result.Success<*> -> Message.Tool.Result(
            id = toolCall.id,
            tool = toolCall.tool,
            content = result.content,
            metaInfo = RequestMetaInfo.create(clock),
            isError = false
        )

        is SafeTool.Result.Failure<*> -> Message.Tool.Result(
            id = toolCall.id,
            tool = toolCall.tool,
            content = result.content,
            metaInfo = RequestMetaInfo.create(clock),
            isError = true
        )
    }
}

private inline fun <reified T> decodeArgs(content: String): T {
    val normalizedContent = if (content.isBlank()) "{}" else content
    return toolArgsJson.decodeFromString(normalizedContent)
}

private fun formatNotes(notes: List<String>, emptyMessage: String): String {
    if (notes.isEmpty()) {
        return emptyMessage
    }

    return notes.mapIndexed { index, note -> "${index + 1}. $note" }
        .joinToString(separator = "\n")
}
