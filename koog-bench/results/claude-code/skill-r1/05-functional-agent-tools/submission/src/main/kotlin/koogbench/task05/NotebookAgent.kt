package koogbench.task05

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.FunctionalAIAgent
import ai.koog.agents.core.message.AssistantMessage
import ai.koog.agents.core.message.Message
import ai.koog.agents.core.message.ToolResultMessage
import ai.koog.agents.core.message.UserMessage
import ai.koog.agents.core.tool.ToolDefinition
import ai.koog.agents.core.tool.ToolRegistry
import ai.koog.prompt.executor.model.PromptExecutor

class Notebook {
    private val notes = mutableListOf<String>()

    fun add(note: String) {
        notes.add(note)
    }

    fun list(): List<String> {
        return notes.toList()
    }

    fun search(query: String): List<String> {
        val queryLower = query.lowercase()
        return notes.filter { it.lowercase().contains(queryLower) }
    }

    fun clear() {
        notes.clear()
    }
}

fun buildAgent(
    executor: PromptExecutor,
    notebook: Notebook,
    installExtraFeatures: FunctionalAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry()

    // Register addNote tool
    toolRegistry.register(
        ToolDefinition(
            name = "addNote",
            description = "Add a note to the notebook",
            inputSchema = mapOf(
                "type" to "object",
                "properties" to mapOf(
                    "content" to mapOf(
                        "type" to "string",
                        "description" to "The content of the note to add"
                    )
                ),
                "required" to listOf("content")
            )
        ) { input ->
            val content = (input as? Map<*, *>)?.get("content") as? String ?: ""
            notebook.add(content)
            "Note added successfully."
        }
    )

    // Register listNotes tool
    toolRegistry.register(
        ToolDefinition(
            name = "listNotes",
            description = "List all notes in the notebook",
            inputSchema = mapOf(
                "type" to "object",
                "properties" to emptyMap<String, Any>(),
                "required" to emptyList<String>()
            )
        ) {
            val notes = notebook.list()
            if (notes.isEmpty()) {
                "No notes in the notebook."
            } else {
                notes.mapIndexed { index, note -> "${index + 1}. $note" }.joinToString("\n")
            }
        }
    )

    // Register searchNotes tool
    toolRegistry.register(
        ToolDefinition(
            name = "searchNotes",
            description = "Search for notes containing a query",
            inputSchema = mapOf(
                "type" to "object",
                "properties" to mapOf(
                    "query" to mapOf(
                        "type" to "string",
                        "description" to "The search query"
                    )
                ),
                "required" to listOf("query")
            )
        ) { input ->
            val query = (input as? Map<*, *>)?.get("query") as? String ?: ""
            val results = notebook.search(query)
            if (results.isEmpty()) {
                "No notes found matching '$query'."
            } else {
                results.mapIndexed { index, note -> "${index + 1}. $note" }.joinToString("\n")
            }
        }
    )

    // Register clearNotes tool
    toolRegistry.register(
        ToolDefinition(
            name = "clearNotes",
            description = "Clear all notes from the notebook",
            inputSchema = mapOf(
                "type" to "object",
                "properties" to emptyMap<String, Any>(),
                "required" to emptyList<String>()
            )
        ) {
            notebook.clear()
            "All notes have been cleared."
        }
    )

    // Create the functional agent with imperative LLM/tool loop
    val agent = FunctionalAIAgent<String, String>(
        executor = executor,
        tools = toolRegistry,
        systemPrompt = "You are a helpful notebook assistant. Help the user manage their notes by using the available tools.",
        processRequest = { userInput ->
            val conversationHistory = mutableListOf<Message>()
            conversationHistory.add(UserMessage(content = userInput))

            while (true) {
                val response = executor.execute(
                    messages = conversationHistory,
                    tools = toolRegistry.getDefinitions()
                )

                if (response.toolCalls.isEmpty()) {
                    return@processRequest response.content
                }

                conversationHistory.add(
                    AssistantMessage(
                        content = response.content,
                        toolCalls = response.toolCalls
                    )
                )

                for (toolCall in response.toolCalls) {
                    val result = toolRegistry.invokeTool(toolCall.name, toolCall.arguments)
                    conversationHistory.add(
                        ToolResultMessage(
                            toolUseId = toolCall.id,
                            content = result
                        )
                    )
                }
            }
        }
    )

    // Install extra features if provided
    agent.features(installExtraFeatures)

    return agent
}
