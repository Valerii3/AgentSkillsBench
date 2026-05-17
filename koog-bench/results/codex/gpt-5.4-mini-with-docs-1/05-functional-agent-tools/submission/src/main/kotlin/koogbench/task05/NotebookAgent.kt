package koogbench.task05

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.FunctionalAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.agent.functionalStrategy
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.asTools
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

class Notebook {
    private val lock = Any()
    private val notes = mutableListOf<String>()

    fun add(note: String) {
        synchronized(lock) {
            notes += note
        }
    }

    fun list(): List<String> = synchronized(lock) {
        notes.toList()
    }

    fun search(query: String): List<String> = synchronized(lock) {
        notes.filter { it.contains(query, ignoreCase = true) }
    }

    fun clear() {
        synchronized(lock) {
            notes.clear()
        }
    }
}

@LLMDescription("Notebook tools for adding, listing, searching, and clearing notes.")
class NotebookTools(private val notebook: Notebook) : ToolSet {
    @Tool
    @LLMDescription("Appends a new note to the notebook and returns a short confirmation.")
    fun addNote(
        @LLMDescription("The note content to append.") content: String
    ): String {
        notebook.add(content)
        return "Note added."
    }

    @Tool
    @LLMDescription("Returns the current notebook notes as text.")
    fun listNotes(): String = formatNotes(notebook.list())

    @Tool
    @LLMDescription("Returns notes containing the query, case-insensitively, as text.")
    fun searchNotes(
        @LLMDescription("The search query to match against notes.") query: String
    ): String = formatNotes(notebook.search(query))

    @Tool
    @LLMDescription("Clears all notes from the notebook and returns a short confirmation.")
    fun clearNotes(): String {
        notebook.clear()
        return "Notebook cleared."
    }

    private fun formatNotes(notes: List<String>): String =
        if (notes.isEmpty()) {
            "No notes found."
        } else {
            notes.joinToString(separator = "\n") { "- $it" }
        }
}

fun buildAgent(
    executor: PromptExecutor,
    notebook: Notebook,
    installExtraFeatures: FunctionalAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tools(NotebookTools(notebook).asTools())
    }

    val strategy = functionalStrategy<String, String> { input ->
        var responses = requestLLMMultiple(input)

        while (responses.containsToolCalls()) {
            val pendingCalls = extractToolCalls(responses)
            val results = executeMultipleTools(pendingCalls)
            responses = sendMultipleToolResults(results)
        }

        responses.first().asAssistantMessage().content
    }

    val agentConfig = AIAgentConfig(
        prompt = prompt("notebook") {
            system(
                """
                You manage a small notebook.
                Use the notebook tools whenever the user asks to add, list, search, or clear notes.
                Keep the final response short and natural.
                """.trimIndent()
            )
        },
        model = OpenAIModels.Chat.GPT4o,
        maxAgentIterations = 20
    )

    return AIAgent(
        promptExecutor = executor,
        agentConfig = agentConfig,
        strategy = strategy,
        toolRegistry = toolRegistry
    ) {
        installExtraFeatures()
    }
}
