package koogbench.task05

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.FunctionalAIAgent
import ai.koog.agents.core.agent.FunctionalAgentBuilder
import ai.koog.agents.core.agent.functionalStrategy
import ai.koog.agents.core.agent.asAssistantMessage
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.tools
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.agents.core.agent.context.containsToolCalls
import ai.koog.agents.core.agent.sendMultipleToolResults
import ai.koog.agents.core.dsl.extension.executeMultipleTools
import ai.koog.agents.core.dsl.extension.extractToolCalls
import ai.koog.agents.core.dsl.extension.requestLLMMultiple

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

@LLMDescription("Notebook tools for adding, listing, searching, and clearing notes.")
class NotebookTools(private val notebook: Notebook) : ToolSet {
    @Tool(customName = "addNote")
    @LLMDescription("Append a note to the notebook.")
    fun addNote(
        @LLMDescription("The note content to store.")
        content: String,
    ): String {
        notebook.add(content)
        return "Added note."
    }

    @Tool(customName = "listNotes")
    @LLMDescription("Return all notes in the notebook.")
    fun listNotes(): String {
        val notes = notebook.list()
        return if (notes.isEmpty()) {
            "Notebook is empty."
        } else {
            notes.joinToString(separator = "\n") { "- $it" }
        }
    }

    @Tool(customName = "searchNotes")
    @LLMDescription("Find notes containing the query, case-insensitively.")
    fun searchNotes(
        @LLMDescription("The search query to match against notes.")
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
    val toolRegistry = ToolRegistry.Builder().apply {
        tools(NotebookTools(notebook))
    }.build()

    val strategy = functionalStrategy<String, String>("notebook-agent") { input ->
        var responses = requestLLMMultiple(input)

        while (containsToolCalls(responses)) {
            val calls = extractToolCalls(responses)
            val results = executeMultipleTools(calls)
            responses = sendMultipleToolResults(results)
        }

        responses.single().asAssistantMessage().content
    }

    val config = ai.koog.agents.core.agent.config.AIAgentConfig(
        prompt = prompt("task05-notebook") {
            system(
                "You manage a small in-memory notebook. " +
                    "Use the provided tools for notebook operations. " +
                    "If the user asks to add, list, search, or clear notes, call the appropriate tool(s) before answering. " +
                    "Keep the final answer short and natural."
            )
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 20,
    )

    return FunctionalAgentBuilder(
        strategy = strategy,
        promptExecutor = executor,
        toolRegistry = toolRegistry,
        config = config,
        featureInstallers = mutableListOf(installExtraFeatures),
    ).build()
}
