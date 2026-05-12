package koogbench.task05

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.FunctionalAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.features.eventHandler.feature.EventHandler
import ai.koog.agents.features.eventHandler.feature.EventHandlerConfig
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.executor.clients.openai.OpenAIModels

class Notebook {
    private val notes = mutableListOf<String>()

    fun add(note: String) {
        notes += note
    }

    fun list(): List<String> = notes.toList()

    fun search(query: String): List<String> = notes.filter { it.contains(query, ignoreCase = true) }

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
            system("You manage a notebook. Use tools when needed, then answer plainly.")
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 20,
    )

    return FunctionalAIAgent(executor, config) {
        installExtraFeatures()

        tool("addNote") { content: String ->
            notebook.add(content)
            "Added note: $content"
        }
        tool("listNotes") {
            val notes = notebook.list()
            if (notes.isEmpty()) "No notes." else notes.joinToString(separator = "\n")
        }
        tool("searchNotes") { query: String ->
            val matches = notebook.search(query)
            if (matches.isEmpty()) "No matching notes." else matches.joinToString(separator = "\n")
        }
        tool("clearNotes") {
            notebook.clear()
            "Cleared all notes."
        }
    }
}
