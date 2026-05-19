package koogbench.task05

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.FunctionalAIAgent
import ai.koog.prompt.executor.model.PromptExecutor

fun buildAgent(
    executor: PromptExecutor,
    notebook: Notebook,
    installExtraFeatures: FunctionalAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    return FunctionalAIAgent(executor) {
        tool("addNote") {
            description = "Add a note to the notebook"
            param("content") { description = "The note content to add" }
            handler { args ->
                val content = args["content"] as String
                notebook.add(content)
                "Note added successfully"
            }
        }

        tool("listNotes") {
            description = "List all notes in the notebook"
            handler { _ ->
                val notes = notebook.list()
                if (notes.isEmpty()) {
                    "No notes in the notebook"
                } else {
                    "Notes:\n" + notes.mapIndexed { i, note -> "${i + 1}. $note" }.joinToString("\n")
                }
            }
        }

        tool("searchNotes") {
            description = "Search notes in the notebook by query"
            param("query") { description = "The search query" }
            handler { args ->
                val query = args["query"] as String
                val results = notebook.search(query)
                if (results.isEmpty()) {
                    "No notes matching '$query'"
                } else {
                    "Matching notes:\n" + results.mapIndexed { i, note -> "${i + 1}. $note" }.joinToString("\n")
                }
            }
        }

        tool("clearNotes") {
            description = "Clear all notes from the notebook"
            handler { _ ->
                notebook.clear()
                "All notes cleared"
            }
        }

        installExtraFeatures()
    }
}
