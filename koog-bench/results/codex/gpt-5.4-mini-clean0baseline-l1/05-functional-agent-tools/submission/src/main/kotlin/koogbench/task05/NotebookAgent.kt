package koogbench.task05

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.FunctionalAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.agent.feature.Feature
import ai.koog.agents.features.tool.feature.Tool
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.dsl.prompt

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

fun buildAgent(
    executor: PromptExecutor,
    notebook: Notebook,
    installExtraFeatures: FunctionalAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String> {
    val config = AIAgentConfig(
        prompt = prompt("task05-notebook") {
            system(
                """
                You are a notebook assistant.
                Help the user manage a small notebook by using tools.
                Keep replies short and natural.
                If multiple notebook operations are needed, call multiple tools before answering.
                """.trimIndent()
            )
        },
        executor = executor,
        maxAgentIterations = 20,
    )

    return FunctionalAIAgent(config) {
        tool("addNote") { content: String ->
            notebook.add(content)
            "Added note."
        }

        tool("listNotes") {
            val notes = notebook.list()
            if (notes.isEmpty()) "Notebook is empty." else notes.joinToString(separator = "\n")
        }

        tool("searchNotes") { query: String ->
            val matches = notebook.search(query)
            if (matches.isEmpty()) "No matching notes." else matches.joinToString(separator = "\n")
        }

        tool("clearNotes") {
            notebook.clear()
            "Notebook cleared."
        }

        installExtraFeatures()
    }
}
