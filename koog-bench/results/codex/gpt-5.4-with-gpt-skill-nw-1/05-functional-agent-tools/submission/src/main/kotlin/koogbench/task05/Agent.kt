package koogbench.task05

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.FunctionalAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.ToolSet
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import java.lang.reflect.Field
import java.lang.reflect.Method

private const val SYSTEM_PROMPT = """
You manage a small in-memory notebook.
Use the notebook tools for every notebook operation.
You may call multiple tools in one run when needed.
After using tools, answer with a short natural-language result.
"""

fun buildAgent(
    executor: PromptExecutor,
    notebook: Notebook,
    installExtraFeatures: FunctionalAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tools(NotebookTools(notebook))
    }

    val config = AIAgentConfig(
        prompt = prompt("task05-notebook-agent") {
            system(SYSTEM_PROMPT.trimIndent())
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 12,
    )

    return FunctionalAIAgent(
        promptExecutor = executor,
        toolRegistry = toolRegistry,
        agentConfig = config,
        installFeatures = {
            installExtraFeatures()
        },
    ) { input: String ->
        runToolLoop(this, input)
    }
}

@LLMDescription("Tools for managing the in-memory notebook.")
private class NotebookTools(
    private val notebook: Notebook,
) : ToolSet {
    @Tool
    @LLMDescription("Append a new note to the notebook.")
    fun addNote(
        @LLMDescription("The note content to append.")
        content: String,
    ): String {
        notebook.add(content)
        return "Added note."
    }

    @Tool
    @LLMDescription("List every note currently stored in the notebook.")
    fun listNotes(): String = formatNotes(notebook.list(), emptyMessage = "No notes.")

    @Tool
    @LLMDescription("Search notes containing the query, case-insensitively.")
    fun searchNotes(
        @LLMDescription("The search text to match against notes.")
        query: String,
    ): String = formatNotes(notebook.search(query), emptyMessage = "No matching notes.")

    @Tool
    @LLMDescription("Clear every note from the notebook.")
    fun clearNotes(): String {
        notebook.clear()
        return "Cleared all notes."
    }
}

private fun formatNotes(notes: List<String>, emptyMessage: String): String =
    if (notes.isEmpty()) {
        emptyMessage
    } else {
        notes.mapIndexed { index, note -> "${index + 1}. $note" }.joinToString("\n")
    }

private fun runToolLoop(context: Any, input: String): String {
    var firstTurn = true

    while (true) {
        val response = invokeRequestLlm(context, input, firstTurn)
        firstTurn = false

        val toolCalls = extractToolCalls(response)
        if (toolCalls.isNotEmpty()) {
            val results = invokeMethod(context, "executeMultipleTools", toolCalls)
            invokeMethod(context, "sendMultipleToolResults", results)
            continue
        }

        return extractAssistantText(response)
            ?: error("LLM response did not expose final assistant text.")
    }
}

private fun invokeRequestLlm(context: Any, input: String, firstTurn: Boolean): Any {
    val zeroArg = findCompatibleMethod(context.javaClass, "requestLLM", 0)
    if (zeroArg != null) {
        return zeroArg.invoke(context)
    }

    if (firstTurn) {
        val oneArg = findCompatibleMethod(context.javaClass, "requestLLM", 1)
        if (oneArg != null) {
            return oneArg.invoke(context, input)
        }
    }

    error("Unable to locate requestLLM on ${context.javaClass.name}.")
}

private fun extractToolCalls(response: Any?): List<Any?> {
    if (response == null) return emptyList()

    val direct = readMember(response, "toolCalls")
    if (direct is List<*>) return direct

    val nested = readMember(response, "message")
    val nestedCalls = readMember(nested, "toolCalls")
    return if (nestedCalls is List<*>) nestedCalls else emptyList()
}

private fun extractAssistantText(response: Any?): String? {
    if (response == null) return null
    if (response is String) return response

    val directText =
        readMember(response, "content") as? String
            ?: readMember(response, "text") as? String
            ?: readMember(response, "messageText") as? String
    if (directText != null) return directText

    val message = readMember(response, "message")
    return readMember(message, "content") as? String
        ?: readMember(message, "text") as? String
        ?: readMember(message, "messageText") as? String
}

private fun invokeMethod(target: Any, name: String, vararg args: Any?): Any {
    val method = findCompatibleMethod(target.javaClass, name, args.size)
        ?: error("Unable to locate $name on ${target.javaClass.name}.")
    return method.invoke(target, *args)
}

private fun findCompatibleMethod(type: Class<*>, name: String, arity: Int): Method? =
    type.methods.firstOrNull { method ->
        method.name == name && method.parameterCount == arity
    }?.also { it.isAccessible = true }

private fun readMember(target: Any?, name: String): Any? {
    if (target == null) return null

    target.javaClass.methods.firstOrNull { method ->
        method.parameterCount == 0 && method.name.equals(name, ignoreCase = true)
    }?.let { getter ->
        getter.isAccessible = true
        return getter.invoke(target)
    }

    val getterName = "get" + name.replaceFirstChar { it.uppercase() }
    target.javaClass.methods.firstOrNull { method ->
        method.parameterCount == 0 && method.name == getterName
    }?.let { getter ->
        getter.isAccessible = true
        return getter.invoke(target)
    }

    return findField(target.javaClass, name)?.let { field ->
        field.isAccessible = true
        field.get(target)
    }
}

private fun findField(type: Class<*>, name: String): Field? {
    var current: Class<*>? = type
    while (current != null) {
        current.declaredFields.firstOrNull { it.name == name }?.let { return it }
        current = current.superclass
    }
    return null
}
