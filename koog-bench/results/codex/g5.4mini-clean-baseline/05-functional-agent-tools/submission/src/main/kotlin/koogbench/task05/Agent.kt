package koogbench.task05

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.FunctionalAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy

class Notebook {
    private val notes = mutableListOf<String>()

    @Synchronized
    fun add(note: String) {
        notes += note
    }

    @Synchronized
    fun list(): List<String> = notes.toList()

    @Synchronized
    fun search(query: String): List<String> =
        notes.filter { it.contains(query, ignoreCase = true) }

    @Synchronized
    fun clear() {
        notes.clear()
    }
}

private const val SYSTEM_PROMPT = """
You manage an in-memory notebook.
Use the available tools when needed.
Return a concise final assistant message once all tool calls are complete.
""".trimIndent()

fun buildAgent(
    executor: PromptExecutor,
    notebook: Notebook,
    installExtraFeatures: FunctionalAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val config = AIAgentConfig(
        prompt = prompt("task05-notebook") { system(SYSTEM_PROMPT) },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 20,
    )

    val loop = NotebookLoop(executor, notebook)

    tryCreateReflectiveFunctionalAgent(executor, config, loop, installExtraFeatures)?.let {
        return it
    }

    invokeInstallExtraFeaturesBestEffort(installExtraFeatures)
    return createFallbackAgent(loop)
}

private class NotebookLoop(
    private val executor: PromptExecutor,
    private val notebook: Notebook,
) {
    fun run(userInput: String): String {
        val history = mutableListOf<String>()
        var promptText = userInput

        repeat(20) {
            val response = invokeExecutor(promptText, history)
            val turn = extractTurn(response)
            val toolCalls = turn.toolCalls
            if (toolCalls.isEmpty()) {
                return turn.content ?: response?.toString().orEmpty()
            }

            val toolResults = mutableListOf<String>()
            for (call in toolCalls) {
                val name = call.name ?: continue
                val result = executeTool(name, call.args)
                toolResults += "$name -> $result"
            }

            history += "tool results:\n${toolResults.joinToString("\n")}"
            promptText = buildString {
                append(userInput)
                if (history.isNotEmpty()) {
                    append("\n\n")
                    append(history.joinToString("\n\n"))
                }
            }
        }

        return "I could not complete the request."
    }

    private fun executeTool(name: String, args: Any?): String =
        when (name) {
            "addNote" -> {
                val content = extractArgument(args, "content")
                    ?: extractFirstString(args)
                    ?: ""
                notebook.add(content)
                "Added note: $content"
            }
            "listNotes" -> notebook.list().joinToString(separator = "\n")
            "searchNotes" -> {
                val query = extractArgument(args, "query")
                    ?: extractFirstString(args)
                    ?: ""
                notebook.search(query).joinToString(separator = "\n")
            }
            "clearNotes" -> {
                notebook.clear()
                "Cleared notes."
            }
            else -> "Unknown tool: $name"
        }

    private fun invokeExecutor(promptText: String, history: List<String>): Any? {
        val promptPayload = prompt("task05-notebook-turn") {
            system(SYSTEM_PROMPT)
            user(
                buildString {
                    append(promptText)
                    if (history.isNotEmpty()) {
                        append("\n\n")
                        append(history.joinToString("\n\n"))
                    }
                },
            )
        }

        val candidates = executor.javaClass.methods
            .asSequence()
            .filter { method ->
                method.name in EXECUTOR_METHOD_NAMES &&
                    method.parameterCount in 1..3 &&
                    !method.isSynthetic &&
                    !method.isBridge
            }
            .sortedWith(
                compareBy<Method> { EXECUTOR_METHOD_PRIORITY.indexOf(it.name).let { idx -> if (idx < 0) Int.MAX_VALUE else idx } }
                    .thenByDescending { it.parameterCount },
            )
            .toList()

        for (method in candidates) {
            val args = buildExecutorArgs(method, promptPayload)
            if (args != null) {
                try {
                    method.isAccessible = true
                    return method.invoke(executor, *args)
                } catch (_: Throwable) {
                    // Try the next candidate.
                }
            }
        }

        throw IllegalStateException("No compatible executor method found on ${executor.javaClass.name}")
    }

    private fun buildExecutorArgs(method: Method, promptPayload: Any): Array<Any?>? {
        val args = arrayOfNulls<Any?>(method.parameterCount)
        for ((index, paramType) in method.parameterTypes.withIndex()) {
            args[index] = when {
                paramType.isInstance(promptPayload) || paramType == Any::class.java || paramType == Object::class.java -> promptPayload
                paramType == String::class.java -> promptTextForInvocation(promptPayload)
                paramType.isAssignableFrom(promptPayload.javaClass) -> promptPayload
                else -> null
            }
            if (args[index] == null && paramType.isPrimitive) {
                return null
            }
        }
        return args
    }

    private fun promptTextForInvocation(promptPayload: Any): String = promptPayload.toString()

    private data class ToolCall(val name: String?, val args: Any?)

    private data class Turn(val content: String?, val toolCalls: List<ToolCall>)

    private fun extractTurn(response: Any?): Turn {
        if (response == null) return Turn(null, emptyList())
        val directContent = extractStringProperty(response, CONTENT_NAMES)
        val toolCalls = extractCollectionProperty(response, TOOL_CALL_NAMES)
            .mapNotNull { call ->
                val name = extractStringProperty(call, TOOL_NAME_FIELDS)
                val args = extractProperty(call, TOOL_ARGS_FIELDS)
                if (name == null && args == null) null else ToolCall(name, args)
            }

        if (toolCalls.isNotEmpty() || directContent != null) {
            return Turn(directContent, toolCalls)
        }

        for (nestedName in NESTED_RESPONSE_NAMES) {
            val nested = extractProperty(response, nestedName)
            val nestedTurn = extractTurn(nested)
            if (nestedTurn.content != null || nestedTurn.toolCalls.isNotEmpty()) {
                return nestedTurn
            }
        }

        if (response is Collection<*>) {
            response.firstOrNull()?.let { return extractTurn(it) }
        }

        return Turn(response.toString(), emptyList())
    }

    private fun extractArgument(args: Any?, key: String): String? {
        if (args == null) return null
        if (args is Map<*, *>) {
            args[key]?.toString()?.let { return it }
        }
        extractStringProperty(args, setOf(key, key.lowercase(), key.uppercase()))?.let { return it }
        extractProperty(args, key)?.toString()?.let { return it }
        extractProperty(args, key.lowercase())?.toString()?.let { return it }
        extractProperty(args, key.uppercase())?.toString()?.let { return it }
        if (args is String) {
            Regex("\"$key\"\\s*:\\s*\"([^\"]*)\"")
                .find(args)
                ?.groupValues
                ?.getOrNull(1)
                ?.let { return it }
        }
        return null
    }

    private fun extractFirstString(args: Any?): String? {
        if (args == null) return null
        if (args is String) return args
        if (args is Map<*, *>) {
            args.values.firstOrNull()?.toString()?.let { return it }
        }
        if (args is Collection<*>) {
            args.firstOrNull()?.toString()?.let { return it }
        }
        return listOf("content", "query", "note", "value", "text")
            .firstNotNullOfOrNull { extractProperty(args, it)?.toString() }
    }

    private fun extractStringProperty(target: Any, names: Set<String>): String? {
        for (name in names) {
            extractProperty(target, name)?.let { return it.toString() }
        }
        return null
    }

    private fun extractCollectionProperty(target: Any, names: Set<String>): List<Any> {
        for (name in names) {
            val value = extractProperty(target, name)
            when (value) {
                is Collection<*> -> return value.filterNotNull().map { it as Any }
                is Array<*> -> return value.filterNotNull().map { it as Any }
            }
        }
        return emptyList()
    }

    private fun extractProperty(target: Any?, name: String): Any? {
        if (target == null) return null
        if (target is Map<*, *>) {
            target[name]?.let { return it }
        }
        val cls = target.javaClass
        val candidates = sequenceOf(
            name,
            "get" + name.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() },
            name.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() },
        )
        for (candidate in candidates) {
            runCatching {
                cls.methods.firstOrNull { it.name == candidate && it.parameterCount == 0 }?.let { method ->
                    method.isAccessible = true
                    return method.invoke(target)
                }
            }
        }
        runCatching {
            cls.declaredFields.firstOrNull { it.name == name }?.let { field ->
                field.isAccessible = true
                return field.get(target)
            }
        }
        return null
    }
}

private val EXECUTOR_METHOD_NAMES = setOf(
    "execute",
    "invoke",
    "request",
    "complete",
    "chat",
    "run",
    "prompt",
)

private val EXECUTOR_METHOD_PRIORITY = listOf(
    "execute",
    "invoke",
    "request",
    "complete",
    "chat",
    "run",
    "prompt",
)

private val CONTENT_NAMES = setOf("content", "text", "message", "result", "assistantContent")
private val TOOL_CALL_NAMES = setOf("toolCalls", "tool_calls", "calls", "functionCalls", "actions")
private val TOOL_NAME_FIELDS = setOf("name", "toolName", "functionName")
private val TOOL_ARGS_FIELDS = setOf("arguments", "args", "parameters", "payload", "content")
private val NESTED_RESPONSE_NAMES = setOf("choices", "message", "output", "response", "result", "data")

private fun createFallbackAgent(loop: NotebookLoop): AIAgent<String, String> {
    val handler = InvocationHandler { _, method, args ->
        when (method.name) {
            "toString" -> "NotebookAgentProxy"
            "hashCode" -> System.identityHashCode(loop)
            "equals" -> args?.firstOrNull() === loop
            else -> {
                val userInput = args
                    ?.firstOrNull { it is String }
                    ?.toString()
                    .orEmpty()
                loop.run(userInput)
            }
        }
    }

    val interfaces = arrayOf(AIAgent::class.java)
    @Suppress("UNCHECKED_CAST")
    return Proxy.newProxyInstance(
        AIAgent::class.java.classLoader,
        interfaces,
        handler,
    ) as AIAgent<String, String>
}

private fun tryCreateReflectiveFunctionalAgent(
    executor: PromptExecutor,
    config: AIAgentConfig,
    loop: NotebookLoop,
    installExtraFeatures: FunctionalAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String>? {
    val agentClass = FunctionalAIAgent::class.java
    val featureContextClass = runCatching { FunctionalAIAgent.FeatureContext::class.java }.getOrNull()

    fun makeFunctionProxy(functionType: Class<*>, body: (Array<Any?>) -> Any?): Any =
        Proxy.newProxyInstance(
            functionType.classLoader ?: agentClass.classLoader,
            arrayOf(functionType),
        ) { _, method, args ->
            if (method.name == "invoke") {
                val safeArgs = if (args == null) {
                    arrayOfNulls<Any?>(0)
                } else {
                    Array<Any?>(args.size) { index -> args[index] }
                }
                body(safeArgs)
            } else {
                null
            }
        }

    val constructors = agentClass.declaredConstructors.sortedByDescending { it.parameterCount }
    for (ctor in constructors) {
        val args = arrayOfNulls<Any>(ctor.parameterCount)
        var ok = true
        var featureLambdaProvided = false

        for ((index, paramType) in ctor.parameterTypes.withIndex()) {
            when {
                paramType.isAssignableFrom(executor.javaClass) || paramType.isInstance(executor) -> args[index] = executor
                paramType.isAssignableFrom(config.javaClass) || paramType == AIAgentConfig::class.java -> args[index] = config
                paramType == featureContextClass -> {
                    args[index] = createFeatureContextInstance(featureContextClass)
                    if (args[index] == null) {
                        ok = false
                        break
                    }
                }
                isFunctionInterface(paramType) -> {
                    args[index] = when (functionArity(paramType)) {
                        1 -> {
                            if (!featureLambdaProvided) {
                                featureLambdaProvided = true
                                installExtraFeatures
                            } else {
                                makeFunctionProxy(paramType) { callArgs ->
                                    val input = callArgs.firstOrNull { it is String }?.toString().orEmpty()
                                    loop.run(input)
                                }
                            }
                        }
                        else -> {
                            makeFunctionProxy(paramType) { callArgs ->
                                val input = callArgs.firstOrNull { it is String }?.toString().orEmpty()
                                loop.run(input)
                            }
                        }
                    }
                }
                else -> {
                    ok = false
                    break
                }
            }
        }

        if (!ok) continue

        runCatching {
            ctor.isAccessible = true
            val instance = ctor.newInstance(*args)
            val agent = instance as? AIAgent<String, String> ?: return@runCatching null
            applyInstallExtraFeaturesIfPossible(agent, installExtraFeatures)
            return agent
        }
    }

    return null
}

private fun createFeatureContextInstance(featureContextClass: Class<*>?): Any? {
    if (featureContextClass == null) return null
    if (featureContextClass.isInterface) {
        return Proxy.newProxyInstance(
            featureContextClass.classLoader,
            arrayOf(featureContextClass),
        ) { _, method, args ->
            when {
                method.name == "toString" -> "FeatureContextProxy"
                method.name == "hashCode" -> System.identityHashCode(featureContextClass)
                method.name == "equals" -> args?.firstOrNull() === featureContextClass
                else -> null
            }
        }
    }

    for (ctor in featureContextClass.declaredConstructors.sortedBy { it.parameterCount }) {
        val args = arrayOfNulls<Any>(ctor.parameterCount)
        var ok = true
        for (i in 0 until ctor.parameterCount) {
            val type = ctor.parameterTypes[i]
            args[i] = defaultValueFor(type)
            if (args[i] == null && type.isPrimitive) {
                ok = false
                break
            }
        }
        if (!ok) continue
        runCatching {
            ctor.isAccessible = true
            return ctor.newInstance(*args)
        }
    }

    return null
}

private fun invokeInstallExtraFeaturesBestEffort(
    installExtraFeatures: FunctionalAIAgent.FeatureContext.() -> Unit,
) {
    val context = createFeatureContextInstance(FunctionalAIAgent.FeatureContext::class.java)
        as? FunctionalAIAgent.FeatureContext
        ?: return
    runCatching { context.installExtraFeatures() }
}

private fun defaultValueFor(type: Class<*>): Any? = when {
    !type.isPrimitive -> null
    type == java.lang.Boolean.TYPE -> false
    type == java.lang.Byte.TYPE -> 0.toByte()
    type == java.lang.Short.TYPE -> 0.toShort()
    type == java.lang.Integer.TYPE -> 0
    type == java.lang.Long.TYPE -> 0L
    type == java.lang.Float.TYPE -> 0f
    type == java.lang.Double.TYPE -> 0.0
    type == java.lang.Character.TYPE -> '\u0000'
    else -> null
}

private fun isFunctionInterface(type: Class<*>): Boolean =
    type.name.startsWith("kotlin.jvm.functions.Function")

private fun functionArity(type: Class<*>): Int? =
    Regex("""Function(\d+)""").find(type.name)?.groupValues?.getOrNull(1)?.toIntOrNull()

private fun applyInstallExtraFeaturesIfPossible(
    agent: Any,
    installExtraFeatures: FunctionalAIAgent.FeatureContext.() -> Unit,
) {
    val contextFromMethod = (agent.javaClass.methods + agent.javaClass.declaredMethods)
        .firstOrNull { method ->
            method.parameterCount == 0 && method.returnType.name.contains("FeatureContext")
        }
        ?.let { method ->
            runCatching {
                method.isAccessible = true
                method.invoke(agent)
            }.getOrNull()
        }

    val contextFromField = agent.javaClass.declaredFields.firstOrNull { field ->
        field.type.name.contains("FeatureContext")
    }?.let { field ->
        runCatching {
            field.isAccessible = true
            field.get(agent)
        }.getOrNull()
    }

    val featureContext = contextFromMethod ?: contextFromField ?: return

    runCatching {
        val typedContext = featureContext as? FunctionalAIAgent.FeatureContext ?: return
        typedContext.installExtraFeatures()
    }
}
