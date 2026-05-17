package koogbench.task05

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.FunctionalAIAgent
import ai.koog.agents.core.agent.functionalStrategy
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

class Notebook {
    private val notes = mutableListOf<String>()

    fun add(note: String) {
        notes += note
    }

    fun list(): List<String> = notes.toList()

    fun search(query: String): List<String> {
        return notes.filter { it.contains(query, ignoreCase = true) }
    }

    fun clear() {
        notes.clear()
    }
}

@LLMDescription("Tools for managing the user's in-memory notebook.")
class NotebookTools(private val notebook: Notebook) : ToolSet {
    @Tool(customName = "addNote")
    @LLMDescription("Append a note to the notebook.")
    fun addNote(
        @LLMDescription("The note content to add to the notebook.")
        content: String,
    ): String {
        notebook.add(content)
        return "Added note."
    }

    @Tool(customName = "listNotes")
    @LLMDescription("List all notes currently stored in the notebook.")
    fun listNotes(): String = renderNotes(notebook.list(), emptyLabel = "No notes.")

    @Tool(customName = "searchNotes")
    @LLMDescription("Search the notebook for notes containing the given query, case-insensitively.")
    fun searchNotes(
        @LLMDescription("The text to search for in existing notes.")
        query: String,
    ): String = renderNotes(notebook.search(query), emptyLabel = "No matching notes.")

    @Tool(customName = "clearNotes")
    @LLMDescription("Clear every note from the notebook.")
    fun clearNotes(): String {
        notebook.clear()
        return "Cleared all notes."
    }

    private fun renderNotes(notes: List<String>, emptyLabel: String): String {
        if (notes.isEmpty()) {
            return emptyLabel
        }

        return notes.mapIndexed { index, note -> "${index + 1}. $note" }.joinToString("\n")
    }
}

fun buildAgent(
    executor: PromptExecutor,
    notebook: Notebook,
    installExtraFeatures: FunctionalAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val tools = NotebookTools(notebook)
    val toolRegistry = ToolRegistry {
        tools(tools)
    }

    val strategy = functionalStrategy<String, String> { input ->
        var responses = requestLLMMultiple(input)

        while (responses.containsToolCalls()) {
            val pendingCalls = extractToolCalls(responses)
            val results = executeMultipleTools(pendingCalls)
            responses = sendMultipleToolResults(results)
        }

        responses.single().asAssistantMessage().content
    }

    return AIAgent(
        promptExecutor = executor,
        systemPrompt = """
            You manage a small notebook for the user.
            Use the notebook tools for every notebook read or write operation.
            You may call multiple tools in one run when needed.
            After finishing tool use, answer with a short natural language response.
        """.trimIndent(),
        llmModel = OpenAIModels.Chat.GPT4oMini,
        toolRegistry = toolRegistry,
        strategy = strategy,
    ) {
        installExtraFeatures()
    }
}
