package koogbench.task05

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.FunctionalAIAgent
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.tools.Tool
import ai.koog.tools.ToolParameter

fun buildAgent(
    executor: PromptExecutor,
    notebook: Notebook,
    installExtraFeatures: FunctionalAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val tools = listOf(
        Tool(
            name = "addNote",
            description = "Add a note to the notebook",
            parameters = listOf(
                ToolParameter(
                    name = "content",
                    type = "string",
                    description = "The note content to add"
                )
            ),
            handler = { params ->
                val content = params["content"] as String
                notebook.add(content)
                "Note added successfully"
            }
        ),
        Tool(
            name = "listNotes",
            description = "List all notes in the notebook",
            parameters = emptyList(),
            handler = { _ ->
                val notes = notebook.list()
                if (notes.isEmpty()) {
                    "No notes in the notebook"
                } else {
                    notes.joinToString("\n- ", "Notes:\n- ")
                }
            }
        ),
        Tool(
            name = "searchNotes",
            description = "Search for notes containing a query",
            parameters = listOf(
                ToolParameter(
                    name = "query",
                    type = "string",
                    description = "The search query"
                )
            ),
            handler = { params ->
                val query = params["query"] as String
                val results = notebook.search(query)
                if (results.isEmpty()) {
                    "No notes found matching '$query'"
                } else {
                    results.joinToString("\n- ", "Found notes:\n- ")
                }
            }
        ),
        Tool(
            name = "clearNotes",
            description = "Clear all notes from the notebook",
            parameters = emptyList(),
            handler = { _ ->
                notebook.clear()
                "Notebook cleared"
            }
        )
    )

    return FunctionalAIAgent.create(
        executor = executor,
        tools = tools,
        systemPrompt = "You are a helpful notebook assistant. Use the available tools to manage the user's notebook.",
        installExtraFeatures = installExtraFeatures
    )
}
