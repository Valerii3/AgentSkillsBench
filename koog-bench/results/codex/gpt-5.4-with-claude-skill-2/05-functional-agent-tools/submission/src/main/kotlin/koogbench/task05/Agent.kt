package koogbench.task05

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.FunctionalAIAgent
import ai.koog.agents.core.agent.functionalStrategy
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.message.Message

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

private class NotebookTools(private val notebook: Notebook) {
    fun addNote(content: String): String {
        notebook.add(content)
        return "Added note: $content"
    }

    fun listNotes(): String = formatNotes(
        notes = notebook.list(),
        heading = "Notes:",
        emptyMessage = "Notebook is empty."
    )

    fun searchNotes(query: String): String = formatNotes(
        notes = notebook.search(query),
        heading = "Matching notes:",
        emptyMessage = "No notes matched \"$query\"."
    )

    fun clearNotes(): String {
        notebook.clear()
        return "Cleared all notes."
    }

    private fun formatNotes(notes: List<String>, heading: String, emptyMessage: String): String {
        if (notes.isEmpty()) {
            return emptyMessage
        }

        return buildString {
            appendLine(heading)
            notes.forEach { appendLine("- $it") }
        }.trimEnd()
    }
}

fun buildAgent(
    executor: PromptExecutor,
    notebook: Notebook,
    installExtraFeatures: FunctionalAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val tools = NotebookTools(notebook)
    val toolRegistry = ToolRegistry {
        tool(NotebookTools::addNote, thisRef = tools)
        tool(NotebookTools::listNotes, thisRef = tools)
        tool(NotebookTools::searchNotes, thisRef = tools)
        tool(NotebookTools::clearNotes, thisRef = tools)
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = """
            You manage an in-memory notebook for the user.
            Use notebook tools when the user asks to add, inspect, search, or clear notes.
            After using tools, answer with the final result for the user.
        """.trimIndent(),
        temperature = 0.0,
        toolRegistry = toolRegistry,
        strategy = functionalStrategy<String, String> { input ->
            var responses = requestLLMMultiple(input)

            while (responses.containsToolCalls()) {
                val toolCalls = extractToolCalls(responses)
                val toolResults = executeMultipleTools(toolCalls)
                responses = sendMultipleToolResults(toolResults)
            }

            finalAssistantContent(responses)
        },
        installFeatures = {
            installExtraFeatures()
        },
    )
}

private fun finalAssistantContent(responses: List<Message.Response>): String {
    val assistantMessages = responses.filterIsInstance<Message.Assistant>()
    require(assistantMessages.isNotEmpty()) {
        "Expected the model to return an assistant message after tool execution."
    }
    return assistantMessages.joinToString("\n") { it.content }
}
