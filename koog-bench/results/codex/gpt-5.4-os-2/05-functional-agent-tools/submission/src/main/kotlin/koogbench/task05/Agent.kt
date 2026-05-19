package koogbench.task05

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.FunctionalAIAgent
import ai.koog.agents.core.agent.FunctionalAgentBuilder
import ai.koog.agents.core.agent.functionalStrategy
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.asToolsByClass
import ai.koog.prompt.dsl.prompt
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
        val needle = query.lowercase()
        return notes.filter { it.lowercase().contains(needle) }
    }

    fun clear() {
        notes.clear()
    }
}

@LLMDescription("Tools for managing a small in-memory notebook.")
class NotebookTools(
    private val notebook: Notebook,
) : ToolSet {
    @Tool(customName = "addNote")
    @LLMDescription("Append a single note to the notebook.")
    fun addNote(
        @LLMDescription("The note content to store.") content: String,
    ): String {
        notebook.add(content)
        return "Added note: $content"
    }

    @Tool(customName = "listNotes")
    @LLMDescription("List all notes currently stored in the notebook.")
    fun listNotes(): String = formatNotes(notebook.list(), emptyMessage = "Notebook is empty.")

    @Tool(customName = "searchNotes")
    @LLMDescription("Search notes by a case-insensitive substring match.")
    fun searchNotes(
        @LLMDescription("Case-insensitive substring to search for.") query: String,
    ): String = formatNotes(
        notebook.search(query),
        emptyMessage = "No notes matched \"$query\".",
    )

    @Tool(customName = "clearNotes")
    @LLMDescription("Remove every note from the notebook.")
    fun clearNotes(): String {
        notebook.clear()
        return "Cleared all notes."
    }

    private fun formatNotes(notes: List<String>, emptyMessage: String): String {
        if (notes.isEmpty()) {
            return emptyMessage
        }

        return notes.mapIndexed { index, note -> "${index + 1}. $note" }.joinToString("\n")
    }
}

fun buildAgent(
    executor: PromptExecutor,
    notebook: Notebook,
    installExtraFeatures: FunctionalAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        NotebookTools(notebook).asToolsByClass().forEach(::tool)
    }

    val strategy = functionalStrategy<String, String>("notebookFunctionalStrategy") { input ->
        var responses = requestLLMMultiple(input)

        while (responses.containsToolCalls()) {
            val toolCalls = extractToolCalls(responses)
            val results = executeMultipleTools(toolCalls)
            responses = sendMultipleToolResults(results)
        }

        responses
            .lastOrNull { it is Message.Assistant }
            ?.let { (it as Message.Assistant).content }
            ?: ""
    }

    return FunctionalAgentBuilder(
        strategy = strategy,
        promptExecutor = executor,
        toolRegistry = toolRegistry,
        config = AIAgentConfig(
            prompt = prompt("notebook-agent") {
                system(
                    """
                    You manage the user's notebook.
                    Use the provided tools to add, list, search, or clear notes.
                    If a request needs multiple tool calls, make all necessary calls before replying.
                    """.trimIndent(),
                )
            },
            model = OpenAIModels.Chat.GPT4oMini,
            maxAgentIterations = 20,
        ),
        featureInstallers = mutableListOf(installExtraFeatures),
    ).build()
}
