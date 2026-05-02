package koogbench.task05

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.FunctionalAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.agent.context.AIAgentFunctionalContext
import ai.koog.agents.core.agent.functionalStrategy
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.message.Message
import kotlin.time.Clock

class Notebook {
    private val notes = mutableListOf<String>()

    fun add(note: String) {
        notes.add(note)
    }

    fun list(): List<String> = notes.toList()

    fun search(query: String): List<String> =
        notes.filter { it.contains(query, ignoreCase = true) }

    fun clear() {
        notes.clear()
    }
}

@LLMDescription("Tools for managing a personal notebook")
class NotebookTools(private val notebook: Notebook) : ToolSet {
    @Tool
    @LLMDescription("Append a note to the notebook")
    fun addNote(@LLMDescription("Note content") content: String): String {
        notebook.add(content)
        return "Note added."
    }

    @Tool
    @LLMDescription("List all notes in the notebook")
    fun listNotes(): String = formatNotes(notebook.list())

    @Tool
    @LLMDescription("Search notes by substring")
    fun searchNotes(@LLMDescription("Search query") query: String): String =
        formatNotes(notebook.search(query))

    @Tool
    @LLMDescription("Clear all notes from the notebook")
    fun clearNotes(): String {
        notebook.clear()
        return "Notes cleared."
    }
}

private fun formatNotes(notes: List<String>): String =
    if (notes.isEmpty()) "No notes." else notes.joinToString("\n")

private fun runNotebookLoop(context: AIAgentFunctionalContext, input: String): String {
    var responses = context.requestLLMMultiple(input)
    while (true) {
        val toolCalls = responses.filterIsInstance<Message.Tool.Call>()
        if (toolCalls.isEmpty()) {
            val assistant = responses.filterIsInstance<Message.Assistant>().firstOrNull()
            return assistant?.content ?: responses.firstOrNull()?.content.orEmpty()
        }
        val results = context.executeMultipleTools(toolCalls, false)
        responses = context.sendMultipleToolResults(results)
    }
}

fun buildAgent(
    executor: PromptExecutor,
    notebook: Notebook,
    installExtraFeatures: FunctionalAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry { tools(NotebookTools(notebook).asTools()) }
    val cfg = AIAgentConfig(
        prompt = prompt("notebook") {
            system(
                "You manage a small notebook. Use tools to add, list, search, or clear notes " +
                    "when needed, and respond with the final answer based on tool results.",
            )
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 50,
    )
    val strategy = functionalStrategy<String, String>("notebook") { context, input ->
        runNotebookLoop(context, input)
    }
    return FunctionalAIAgent(
        promptExecutor = executor,
        agentConfig = cfg,
        strategy = strategy,
        toolRegistry = toolRegistry,
        id = "notebook-agent",
        clock = Clock.System,
        installFeatures = installExtraFeatures,
    )
}
