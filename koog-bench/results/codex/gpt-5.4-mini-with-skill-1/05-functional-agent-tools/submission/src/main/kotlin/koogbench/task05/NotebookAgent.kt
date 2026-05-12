package koogbench.task05

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.FunctionalAIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.tools
import ai.koog.agents.ext.agent.chatAgentStrategy
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import java.util.Locale

class Notebook {
    private val notes = mutableListOf<String>()

    @Synchronized
    fun add(note: String) {
        notes.add(note)
    }

    @Synchronized
    fun list(): List<String> = notes.toList()

    @Synchronized
    fun search(query: String): List<String> {
        val normalizedQuery = query.lowercase(Locale.ROOT)
        return notes.filter { it.lowercase(Locale.ROOT).contains(normalizedQuery) }
    }

    @Synchronized
    fun clear() {
        notes.clear()
    }
}

@LLMDescription("Notebook management tools")
class NotebookToolSet(
    private val notebook: Notebook,
) : ToolSet {

    @Tool
    fun addNote(content: String): String {
        notebook.add(content)
        return "Added note."
    }

    @Tool
    fun listNotes(): String {
        val notes = notebook.list()
        return formatNotes(notes, emptyMessage = "No notes.")
    }

    @Tool
    fun searchNotes(query: String): String {
        val matches = notebook.search(query)
        return formatNotes(matches, emptyMessage = "No matching notes.")
    }

    @Tool
    fun clearNotes(): String {
        notebook.clear()
        return "Notebook cleared."
    }

    private fun formatNotes(notes: List<String>, emptyMessage: String): String {
        if (notes.isEmpty()) {
            return emptyMessage
        }
        return notes.withIndex()
            .joinToString(separator = "\n") { (index, note) -> "${index + 1}. $note" }
    }
}

fun buildAgent(
    executor: PromptExecutor,
    notebook: Notebook,
    installExtraFeatures: FunctionalAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tools(NotebookToolSet(notebook))
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = chatAgentStrategy(),
        toolRegistry = toolRegistry,
        systemPrompt = buildString {
            appendLine("You manage a small in-memory notebook.")
            appendLine("Use the notebook tools to add, list, search, or clear notes as needed.")
            appendLine("If the user requests multiple notebook operations, call the necessary tools before answering.")
            appendLine("Keep the final response short, natural, and direct.")
        }.trim(),
        maxIterations = 20,
        installFeatures = installExtraFeatures,
    )
}
