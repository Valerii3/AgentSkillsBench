package koogbench.task05

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.FunctionalAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.prompt.executor.model.PromptExecutor

class Notebook {
    private val notes = mutableListOf<String>()

    fun add(note: String) {
        notes.add(note)
    }

    fun list(): List<String> = notes.toList()

    fun search(query: String): List<String> {
        val lowerQuery = query.lowercase()
        return notes.filter { it.lowercase().contains(lowerQuery) }
    }

    fun clear() {
        notes.clear()
    }
}

fun buildAgent(
    executor: PromptExecutor,
    notebook: Notebook,
    installExtraFeatures: FunctionalAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> = FunctionalAIAgent.create(
    AIAgentConfig(
        prompt = executor.prompt,
        model = executor.model,
    ),
) {
    // Register addNote tool with 'content' parameter
    tool("addNote") { args ->
        val content = args["content"] as? String ?: return@tool "Error: content parameter required"
        notebook.add(content)
        "Note added successfully."
    }

    // Register listNotes tool
    tool("listNotes") { _ ->
        val notes = notebook.list()
        if (notes.isEmpty()) "No notes in the notebook."
        else notes.joinToString("\n")
    }

    // Register searchNotes tool with 'query' parameter
    tool("searchNotes") { args ->
        val query = args["query"] as? String ?: return@tool "Error: query parameter required"
        val results = notebook.search(query)
        if (results.isEmpty()) "No notes found matching the query."
        else results.joinToString("\n")
    }

    // Register clearNotes tool
    tool("clearNotes") { _ ->
        notebook.clear()
        "All notes cleared."
    }

    // Install extra features
    installExtraFeatures()
}
