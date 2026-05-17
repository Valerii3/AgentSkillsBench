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

@LLMDescription("Tools for managing a small in-memory notebook.")
class NotebookTools(
    private val notebook: Notebook,
) : ToolSet {
    @Tool(customName = "addNote")
    @LLMDescription("Add a note to the notebook.")
    fun addNote(
        @LLMDescription("The note content to append to the notebook.")
        content: String,
    ): String {
        notebook.add(content)
        return "Added note: $content"
    }

    @Tool(customName = "listNotes")
    @LLMDescription("List all notes currently stored in the notebook.")
    fun listNotes(): String {
        val notes = notebook.list()
        return if (notes.isEmpty()) {
            "No notes."
        } else {
            notes.joinToString(separator = "\n") { "- $it" }
        }
    }

    @Tool(customName = "searchNotes")
    @LLMDescription("Search notes by case-insensitive substring match.")
    fun searchNotes(
        @LLMDescription("The case-insensitive text to search for in stored notes.")
        query: String,
    ): String {
        val matches = notebook.search(query)
        return if (matches.isEmpty()) {
            "No matching notes."
        } else {
            matches.joinToString(separator = "\n") { "- $it" }
        }
    }

    @Tool(customName = "clearNotes")
    @LLMDescription("Remove every note from the notebook.")
    fun clearNotes(): String {
        notebook.clear()
        return "Cleared all notes."
    }
}

fun buildAgent(
    executor: PromptExecutor,
    notebook: Notebook,
    installExtraFeatures: FunctionalAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tools(NotebookTools(notebook))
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
        systemPrompt =
            """
            You manage an in-memory notebook for the user.
            Use notebook tools to add, list, search, or clear notes instead of inventing notebook state.
            You may call multiple tools in one run when needed.
            After using tools, reply with a short natural-language answer that reflects the tool results.
            """.trimIndent(),
        llmModel = OpenAIModels.Chat.GPT4oMini,
        toolRegistry = toolRegistry,
        strategy = strategy,
    ) {
        installExtraFeatures()
    }
}
