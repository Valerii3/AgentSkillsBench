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

class Notebook {
    private val notes = mutableListOf<String>()

    fun add(note: String) {
        notes += note
    }

    fun list(): List<String> = notes.toList()

    fun search(query: String): List<String> =
        notes.filter { it.contains(query, ignoreCase = true) }

    fun clear() {
        notes.clear()
    }
}

private const val MAX_TOOL_ROUNDS = 8

private const val NOTEBOOK_INSTRUCTIONS = """
You manage a notebook for the user.
Use the available tools when needed.
Keep the final answer short and natural.
"""

private class NotebookToolSet(
    private val notebook: Notebook,
) : ToolSet {
    @Tool("addNote")
    @LLMDescription("Append a new note to the notebook.")
    fun addNote(
        @LLMDescription("The note content to append.")
        content: String,
    ): String {
        notebook.add(content)
        return "Added note."
    }

    @Tool("listNotes")
    @LLMDescription("Return all current notebook notes.")
    fun listNotes(): String = formatNotes(notebook.list(), emptyLabel = "Notebook is empty.")

    @Tool("searchNotes")
    @LLMDescription("Return notes that contain the query, case-insensitively.")
    fun searchNotes(
        @LLMDescription("The search query.")
        query: String,
    ): String = formatNotes(
        notebook.search(query),
        emptyLabel = "No notes matched \"$query\".",
    )

    @Tool("clearNotes")
    @LLMDescription("Remove all notes from the notebook.")
    fun clearNotes(): String {
        notebook.clear()
        return "Cleared notebook."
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
        var prompt = buildNotebookPrompt(input, emptyList())
        var lastResponse = requestLLM(prompt)

        repeat(MAX_TOOL_ROUNDS) {
            val toolCalls = lastResponse.extractToolCalls()
            if (toolCalls.isEmpty()) {
                return@functionalStrategy lastResponse.asAssistantMessage().content
            }

            val toolOutputs = toolCalls.mapNotNull { call ->
                invokeStrategyTool(this, call) ?: executeToolCall(call, notebook)
            }

            if (toolOutputs.isEmpty()) {
                return@functionalStrategy lastResponse.asAssistantMessage().content
            }

            prompt = buildNotebookPrompt(input, toolOutputs)
            lastResponse = requestLLM(prompt)
        }

        lastResponse.asAssistantMessage().content
    }

    val featureContext = prepareFeatureContext(installExtraFeatures)
    val agents = listOf(
        FunctionalAIAgent::class.java,
        AIAgent::class.java,
    )

    for (agentType in agents) {
        instantiateAgent(agentType, executor, toolRegistry, strategy, installExtraFeatures, featureContext)?.let {
            @Suppress("UNCHECKED_CAST")
            return it as AIAgent<String, String>
        }
    }

    error("Unable to construct a Koog agent with the available runtime API.")
}

private fun invokeStrategyTool(strategyContext: Any, call: Any): String? {
    val name = call.readStringProperty("toolName", "name", "tool") ?: return null
    val arguments = call.readProperty("arguments", "args", "parameters", "payload")

    val methodNames = listOf("requestTool", "callTool", "executeTool", "runTool")
    for (method in strategyContext.javaClass.methods) {
        if (method.name !in methodNames) {
            continue
        }

        when (method.parameterCount) {
            1 -> {
                val parameterType = method.parameterTypes[0]
                if (parameterType.isAssignableFrom(call.javaClass)) {
                    return method.invoke(strategyContext, call)?.toString()
                }
                if (parameterType == String::class.java) {
                    return method.invoke(strategyContext, name)?.toString()
                }
            }
            2 -> {
                val first = method.parameterTypes[0]
                val second = method.parameterTypes[1]
                if (first == String::class.java && second.isAssignableFrom(arguments?.javaClass ?: Any::class.java)) {
                    return method.invoke(strategyContext, name, arguments)?.toString()
                }
                if (first == String::class.java && second == String::class.java) {
                    return method.invoke(
                        strategyContext,
                        name,
                        extractSingleStringArgument(arguments, name) ?: "",
                    )?.toString()
                }
            }
        }
    }

    return null
}

private fun buildNotebookPrompt(input: String, toolOutputs: List<String>): String = buildString {
    append(NOTEBOOK_INSTRUCTIONS.trim())
    append("\n\nUser request:\n")
    append(input)
    if (toolOutputs.isNotEmpty()) {
        append("\n\nTool results:\n")
        toolOutputs.forEach { output ->
            append(output)
            append('\n')
        }
    }
    append("\nReply with the final answer only if no more tools are needed.")
}

private fun formatNotes(notes: List<String>, emptyLabel: String): String =
    if (notes.isEmpty()) {
        emptyLabel
    } else {
        notes.joinToString(separator = "\n", prefix = "Notes:\n") { "- $it" }
    }

private fun Any.extractToolCalls(): List<Any> {
    val raw = readProperty("toolCalls", "tool_calls", "calls") ?: return emptyList()
    return when (raw) {
        is Iterable<*> -> raw.filterNotNull()
        is Array<*> -> raw.filterNotNull().toList()
        else -> emptyList()
    }
}

private fun executeToolCall(call: Any, notebook: Notebook): String? {
    val name = call.readStringProperty("toolName", "name", "tool") ?: return null
    val arguments = call.readProperty("arguments", "args", "parameters", "payload")

    return when (name) {
        "addNote" -> {
            val content = extractSingleStringArgument(arguments, "content") ?: return null
            notebook.add(content)
            "Added note."
        }
        "listNotes" -> formatNotes(notebook.list(), emptyLabel = "Notebook is empty.")
        "searchNotes" -> {
            val query = extractSingleStringArgument(arguments, "query") ?: return null
            formatNotes(notebook.search(query), emptyLabel = "No notes matched \"$query\".")
        }
        "clearNotes" -> {
            notebook.clear()
            "Cleared notebook."
        }
        else -> null
    }
}

private fun extractSingleStringArgument(arguments: Any?, preferredKey: String): String? {
    when (arguments) {
        null -> return null
        is String -> {
            val keyed = Regex("\"$preferredKey\"\\s*:\\s*\"((?:\\\\.|[^\"])*)\"").find(arguments)
                ?.groupValues
                ?.getOrNull(1)
                ?.unescapeJsonString()
            if (keyed != null) return keyed

            val generic = Regex("\"((?:\\\\.|[^\"])*)\"").find(arguments)?.groupValues?.getOrNull(1)
            return generic?.unescapeJsonString()
        }
        is Map<*, *> -> {
            val preferred = arguments[preferredKey]?.toString()
            if (!preferred.isNullOrBlank()) return preferred
            return arguments.values.firstOrNull()?.toString()
        }
        is Iterable<*> -> return arguments.filterNotNull().firstOrNull()?.toString()
    }

    arguments.readStringProperty(preferredKey, "value", "content", "query")?.let { return it }

    val firstStringMethod = arguments.javaClass.methods.firstOrNull {
        it.parameterCount == 0 && it.returnType == String::class.java
    }
    if (firstStringMethod != null) {
        return firstStringMethod.invoke(arguments) as? String
    }

    return arguments.toString().takeIf { it.isNotBlank() }
}

private fun String.unescapeJsonString(): String =
    replace("\\\"", "\"")
        .replace("\\\\", "\\")
        .replace("\\n", "\n")
        .replace("\\r", "\r")
        .replace("\\t", "\t")

private fun Any.readProperty(vararg names: String): Any? {
    val type = javaClass
    for (name in names) {
        type.methods.firstOrNull { method ->
            method.parameterCount == 0 && method.name == name
        }?.let { return it.invoke(this) }

        val getter = "get" + name.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
        type.methods.firstOrNull { method ->
            method.parameterCount == 0 && method.name == getter
        }?.let { return it.invoke(this) }

        type.declaredFields.firstOrNull { field -> field.name == name }?.let { field ->
            field.isAccessible = true
            return field.get(this)
        }
    }
    return null
}

private fun Any.readStringProperty(vararg names: String): String? =
    readProperty(*names)?.toString()

private fun prepareFeatureContext(
    installExtraFeatures: FunctionalAIAgent.FeatureContext.() -> Unit,
): Any? {
    val contextType = FunctionalAIAgent.FeatureContext::class.java
    val ctor = contextType.declaredConstructors.firstOrNull { it.parameterCount == 0 } ?: return null
    ctor.isAccessible = true
    val context = ctor.newInstance()
    @Suppress("UNCHECKED_CAST")
    (installExtraFeatures as (Any) -> Unit).invoke(context)
    return context
}

private fun <T : Any> instantiateAgent(
    agentType: Class<T>,
    executor: PromptExecutor,
    toolRegistry: ToolRegistry,
    strategy: Any,
    installExtraFeatures: FunctionalAIAgent.FeatureContext.() -> Unit,
    featureContext: Any?,
): T? {
    for (ctor in agentType.constructors.sortedByDescending { it.parameterCount }) {
        val args = arrayOfNulls<Any?>(ctor.parameterCount)
        val usedValues = mutableSetOf<Any>()
        var valid = true

        for ((index, parameterType) in ctor.parameterTypes.withIndex()) {
            val value = selectConstructorArgument(
                parameterType = parameterType,
                executor = executor,
                toolRegistry = toolRegistry,
                strategy = strategy,
                installExtraFeatures = installExtraFeatures,
                featureContext = featureContext,
                usedValues = usedValues,
            )

            if (value == UnmatchedArgument) {
                valid = false
                break
            }

            args[index] = value
            if (value != null) {
                usedValues += value
            }
        }

        if (!valid) {
            continue
        }

        try {
            @Suppress("UNCHECKED_CAST")
            return ctor.newInstance(*args) as T
        } catch (_: ReflectiveOperationException) {
            // Try the next constructor shape.
        } catch (_: IllegalArgumentException) {
            // Try the next constructor shape.
        }
    }

    return null
}

private object UnmatchedArgument

private fun selectConstructorArgument(
    parameterType: Class<*>,
    executor: PromptExecutor,
    toolRegistry: ToolRegistry,
    strategy: Any,
    installExtraFeatures: FunctionalAIAgent.FeatureContext.() -> Unit,
    featureContext: Any?,
    usedValues: Set<Any>,
): Any? {
    fun available(value: Any?): Boolean = value != null && value !in usedValues

    when {
        parameterType.isAssignableFrom(executor.javaClass) && available(executor) -> return executor
        parameterType.isAssignableFrom(toolRegistry.javaClass) && available(toolRegistry) -> return toolRegistry
        parameterType.isAssignableFrom(strategy.javaClass) && available(strategy) -> return strategy
        featureContext != null && parameterType.isAssignableFrom(featureContext.javaClass) && available(featureContext) -> return featureContext
        parameterType.name == "kotlin.jvm.functions.Function1" || parameterType.name == "kotlin.jvm.functions.Function0" -> {
            if (available(installExtraFeatures)) {
                return installExtraFeatures
            }
        }
        parameterType.name.contains("PromptExecutor") && available(executor) -> return executor
        parameterType.name.contains("ToolRegistry") && available(toolRegistry) -> return toolRegistry
        parameterType.name.contains("Strategy") && available(strategy) -> return strategy
        parameterType.name.contains("FeatureContext") && featureContext != null && available(featureContext) -> return featureContext
    }

    val executorValue = findRuntimeValueOfType(parameterType, executor)
    if (executorValue != null && available(executorValue)) {
        return executorValue
    }

    return if (parameterType.isPrimitive) defaultPrimitiveValue(parameterType) else UnmatchedArgument
}

private fun findRuntimeValueOfType(parameterType: Class<*>, executor: PromptExecutor): Any? {
    if (parameterType.isAssignableFrom(executor.javaClass)) {
        return executor
    }

    for (method in executor.javaClass.methods) {
        if (method.parameterCount == 0 && parameterType.isAssignableFrom(method.returnType)) {
            try {
                method.isAccessible = true
                val value = method.invoke(executor)
                if (value != null) {
                    return value
                }
            } catch (_: ReflectiveOperationException) {
                // Ignore and keep probing.
            }
        }
    }

    return null
}

private fun defaultPrimitiveValue(type: Class<*>): Any? = when (type) {
    java.lang.Boolean.TYPE -> false
    java.lang.Byte.TYPE -> 0.toByte()
    java.lang.Short.TYPE -> 0.toShort()
    java.lang.Integer.TYPE -> 0
    java.lang.Long.TYPE -> 0L
    java.lang.Float.TYPE -> 0f
    java.lang.Double.TYPE -> 0.0
    java.lang.Character.TYPE -> '\u0000'
    else -> null
}
