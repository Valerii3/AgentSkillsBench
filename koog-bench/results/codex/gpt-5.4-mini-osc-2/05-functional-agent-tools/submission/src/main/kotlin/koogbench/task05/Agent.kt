package koogbench.task05

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.FunctionalAIAgent
import ai.koog.agents.core.agent.functionalStrategy
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.asTools
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.executor.clients.openai.OpenAIModels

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

class NotebookToolSet(private val notebook: Notebook) : ToolSet {
    @Tool("addNote")
    @LLMDescription("Append a single note to the notebook.")
    fun addNote(
        @LLMDescription("The note content to add.")
        content: String,
    ): String {
        notebook.add(content)
        return "Note added."
    }

    @Tool("listNotes")
    @LLMDescription("List all notes currently stored in the notebook.")
    fun listNotes(): String {
        val notes = notebook.list()
        return if (notes.isEmpty()) {
            "No notes."
        } else {
            notes.joinToString(separator = "\n")
        }
    }

    @Tool("searchNotes")
    @LLMDescription("Search notes for a case-insensitive substring.")
    fun searchNotes(
        @LLMDescription("The search query.")
        query: String,
    ): String {
        val matches = notebook.search(query)
        return if (matches.isEmpty()) {
            "No matching notes."
        } else {
            matches.joinToString(separator = "\n")
        }
    }

    @Tool("clearNotes")
    @LLMDescription("Remove all notes from the notebook.")
    fun clearNotes(): String {
        notebook.clear()
        return "Notebook cleared."
    }
}

fun buildAgent(
    executor: PromptExecutor,
    notebook: Notebook,
    installExtraFeatures: FunctionalAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tools(NotebookToolSet(notebook).asTools())
    }

    val strategy = functionalStrategy<String, String> { input ->
        var responses = requestLLMMultiple(input)

        while (containsToolCalls(responses)) {
            val calls = extractToolCalls(responses)
            val results = executeMultipleTools(calls)
            responses = sendMultipleToolResults(results)
        }

        responses.single().asAssistantMessage().content
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = strategy,
        toolRegistry = toolRegistry,
        systemPrompt = "You manage a small notebook and use the available tools when helpful.",
    ) {
        installExtraFeatures()
    }
}
