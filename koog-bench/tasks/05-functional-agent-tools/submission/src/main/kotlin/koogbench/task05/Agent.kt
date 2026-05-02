package koogbench.task05

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.FunctionalAIAgent
import ai.koog.agents.core.agent.functionalStrategy
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

class Notebook {
    private val notes = mutableListOf<String>()

    fun add(note: String) {
        notes.add(note)
    }

    fun list(): List<String> = notes.toList()

    fun search(query: String): List<String> = notes.filter { it.contains(query, ignoreCase = true) }

    fun clear() {
        notes.clear()
    }
}

@LLMDescription("Tools for managing the user's notebook")
class NotebookTools(private val notebook: Notebook) : ToolSet {
    @Tool
    @LLMDescription("Append a note to the notebook")
    fun addNote(@LLMDescription("Content of the note to add") content: String): String {
        notebook.add(content)
        return "Added note: $content"
    }

    @Tool
    @LLMDescription("List all notes currently stored in the notebook")
    fun listNotes(): String {
        val all = notebook.list()
        return if (all.isEmpty()) "Notebook is empty" else all.joinToString("\n")
    }

    @Tool
    @LLMDescription("Return notes that contain the given query substring (case-insensitive)")
    fun searchNotes(@LLMDescription("Substring to look for in stored notes") query: String): String {
        val matches = notebook.search(query)
        return if (matches.isEmpty()) "No notes match '$query'" else matches.joinToString("\n")
    }

    @Tool
    @LLMDescription("Remove all notes from the notebook")
    fun clearNotes(): String {
        notebook.clear()
        return "Notebook cleared"
    }
}

fun buildAgent(
    executor: PromptExecutor,
    notebook: Notebook,
    installExtraFeatures: FunctionalAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry { tools(NotebookTools(notebook).asTools()) }

    val strategy = functionalStrategy<String, String> { input ->
        var responses = requestLLMMultiple(input)
        while (containsToolCalls(responses)) {
            val calls = extractToolCalls(responses)
            val results = executeMultipleTools(calls)
            responses = sendMultipleToolResults(results)
        }
        asAssistantMessage(responses.single()).content
    }

    val cfg = AIAgentConfig(
        prompt = prompt("notebook-agent") {
            system("Use notebook tools to manage the user's notes.")
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 50,
    )

    return AIAgent(
        promptExecutor = executor,
        agentConfig = cfg,
        strategy = strategy,
        toolRegistry = toolRegistry,
    ) {
        installExtraFeatures()
    }
}
