package koogbench.task05

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.FunctionalAIAgent
import ai.koog.prompt.executor.model.PromptExecutor

fun buildAgent(
    executor: PromptExecutor,
    notebook: Notebook,
    installExtraFeatures: FunctionalAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> =
    FunctionalAIAgent.build(executor) {
        tool("addNote") { args: Map<String, Any> ->
            val content = args["content"] as? String ?: return@tool "Error: content required"
            notebook.add(content)
            "Note added: '$content'"
        }

        tool("listNotes") { _: Map<String, Any> ->
            val notes = notebook.list()
            if (notes.isEmpty()) "No notes in the notebook"
            else notes.mapIndexed { idx, note -> "${idx + 1}. $note" }.joinToString("\n")
        }

        tool("searchNotes") { args: Map<String, Any> ->
            val query = args["query"] as? String ?: return@tool "Error: query required"
            val results = notebook.search(query)
            if (results.isEmpty()) "No notes found matching '$query'"
            else results.mapIndexed { idx, note -> "${idx + 1}. $note" }.joinToString("\n")
        }

        tool("clearNotes") { _: Map<String, Any> ->
            notebook.clear()
            "All notes cleared"
        }

        installExtraFeatures()
    }
