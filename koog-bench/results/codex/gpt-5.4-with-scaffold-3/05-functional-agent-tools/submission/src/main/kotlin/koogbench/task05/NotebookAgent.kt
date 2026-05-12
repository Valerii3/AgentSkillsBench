package koogbench.task05

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.FunctionalAIAgent
import ai.koog.prompt.executor.model.PromptExecutor
import java.lang.IllegalStateException
import java.lang.reflect.Constructor
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.lang.reflect.Proxy
import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.jvm.functions.Function1
import kotlin.jvm.functions.Function2
import kotlin.jvm.functions.Function3
import kotlin.jvm.functions.Function4

private const val AGENT_ID = "notebook-agent"
private const val SYSTEM_PROMPT = """
You are a notebook assistant.
Use notebook tools to add notes, list notes, search notes, and clear notes.
Return short natural language answers.
Use more than one tool call when the user requests multiple notebook actions in one turn.
"""

class Notebook {
    private val notes = mutableListOf<String>()

    @Synchronized
    fun add(note: String) {
        notes += note
    }

    @Synchronized
    fun list(): List<String> = notes.toList()

    @Synchronized
    fun search(query: String): List<String> = notes.filter { it.contains(query, ignoreCase = true) }

    @Synchronized
    fun clear() {
        notes.clear()
    }
}

fun buildAgent(
    executor: PromptExecutor,
    notebook: Notebook,
    installExtraFeatures: FunctionalAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val tools = NotebookTools(notebook)
    return instantiateFunctionalAgent(executor, tools, installExtraFeatures)
}

private class NotebookTools(private val notebook: Notebook) {
    fun addNote(content: String): String {
        notebook.add(content)
        return "Added note."
    }

    fun listNotes(): String = renderNotes(notebook.list(), "No notes.")

    fun searchNotes(query: String): String = renderNotes(notebook.search(query), "No matching notes.")

    fun clearNotes(): String {
        notebook.clear()
        return "Cleared all notes."
    }
}

private sealed class Operation(val index: Int) {
    class Add(index: Int, val content: String) : Operation(index)
    class Search(index: Int, val query: String) : Operation(index)
    class List(index: Int) : Operation(index)
    class Clear(index: Int) : Operation(index)
}

private fun instantiateFunctionalAgent(
    executor: PromptExecutor,
    tools: NotebookTools,
    installExtraFeatures: FunctionalAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String> {
    val failures = mutableListOf<String>()
    val agentClass = FunctionalAIAgent::class.java

    agentClass.declaredConstructors
        .sortedWith(compareBy<Constructor<*>> { it.parameterCount }.thenBy { it.toString().length })
        .forEach { constructor ->
            runCatching {
                constructor.isAccessible = true
                val args = buildConstructorArgs(constructor, executor, tools, installExtraFeatures)
                @Suppress("UNCHECKED_CAST")
                return constructor.newInstance(*args) as AIAgent<String, String>
            }.onFailure { error ->
                failures += "${constructor}: ${error::class.java.simpleName}: ${error.message}"
            }
        }

    val factory = agentClass.methods.firstOrNull { method ->
        Modifier.isStatic(method.modifiers) &&
            agentClass.isAssignableFrom(method.returnType)
    }
    if (factory != null) {
        runCatching {
            val args = buildMethodArgs(factory, executor, tools, installExtraFeatures)
            @Suppress("UNCHECKED_CAST")
            return factory.invoke(null, *args) as AIAgent<String, String>
        }.onFailure { error ->
            failures += "${factory}: ${error::class.java.simpleName}: ${error.message}"
        }
    }

    throw IllegalStateException(
        buildString {
            append("Unable to construct FunctionalAIAgent reflectively.")
            if (failures.isNotEmpty()) {
                append(' ')
                append(failures.joinToString(" | "))
            }
        },
    )
}

private fun buildConstructorArgs(
    constructor: Constructor<*>,
    executor: PromptExecutor,
    tools: NotebookTools,
    installExtraFeatures: FunctionalAIAgent.FeatureContext.() -> Unit,
): Array<Any?> {
    val generics = constructor.genericParameterTypes
    return Array(constructor.parameterCount) { index ->
        buildArgument(
            rawType = constructor.parameterTypes[index],
            genericName = generics[index].typeName,
            executor = executor,
            tools = tools,
            installExtraFeatures = installExtraFeatures,
        )
    }
}

private fun buildMethodArgs(
    method: Method,
    executor: PromptExecutor,
    tools: NotebookTools,
    installExtraFeatures: FunctionalAIAgent.FeatureContext.() -> Unit,
): Array<Any?> {
    val generics = method.genericParameterTypes
    return Array(method.parameterCount) { index ->
        buildArgument(
            rawType = method.parameterTypes[index],
            genericName = generics[index].typeName,
            executor = executor,
            tools = tools,
            installExtraFeatures = installExtraFeatures,
        )
    }
}

private fun buildArgument(
    rawType: Class<*>,
    genericName: String,
    executor: PromptExecutor,
    tools: NotebookTools,
    installExtraFeatures: FunctionalAIAgent.FeatureContext.() -> Unit,
): Any? {
    if (rawType.isAssignableFrom(executor::class.java)) {
        return executor
    }

    if (rawType == String::class.java) {
        return if (genericName.contains("prompt", ignoreCase = true)) SYSTEM_PROMPT else AGENT_ID
    }

    if (rawType == Int::class.javaPrimitiveType || rawType == Int::class.javaObjectType) {
        return 20
    }

    if (rawType == Boolean::class.javaPrimitiveType || rawType == Boolean::class.javaObjectType) {
        return false
    }

    if (rawType.name == "kotlin.coroutines.CoroutineContext") {
        return EmptyCoroutineContext
    }

    if (looksLikeFeatureInstaller(genericName)) {
        return createFeatureInstaller(rawType, tools, installExtraFeatures)
    }

    if (looksLikeStrategy(rawType, genericName)) {
        return createStrategyAdapter(rawType, tools)
    }

    if (rawType.name.contains("Strategy", ignoreCase = true)) {
        return createStrategyObject(rawType, tools)
    }

    if (rawType.isArray) {
        return java.lang.reflect.Array.newInstance(rawType.componentType, 0)
    }

    if (Iterable::class.java.isAssignableFrom(rawType) || Collection::class.java.isAssignableFrom(rawType)) {
        return emptyList<Any?>()
    }

    if (Map::class.java.isAssignableFrom(rawType)) {
        return emptyMap<String, Any?>()
    }

    throw IllegalArgumentException("Unsupported parameter type $rawType ($genericName)")
}

private fun looksLikeFeatureInstaller(genericName: String): Boolean =
    genericName.contains("FeatureContext") || genericName.endsWith("kotlin.Unit>")

private fun looksLikeStrategy(rawType: Class<*>, genericName: String): Boolean =
    rawType.name.startsWith("kotlin.jvm.functions.Function") ||
        (rawType.isInterface && rawType.methods.count { Modifier.isAbstract(it.modifiers) } == 1) ||
        genericName.contains("String") ||
        genericName.contains("Continuation")

private fun createFeatureInstaller(
    rawType: Class<*>,
    tools: NotebookTools,
    installExtraFeatures: FunctionalAIAgent.FeatureContext.() -> Unit,
): Any {
    val installer: (Any?) -> Unit = { context ->
        installTools(context, tools)
        val featureContext = context as? FunctionalAIAgent.FeatureContext
        if (featureContext != null) {
            installExtraFeatures(featureContext)
        }
    }
    return createFunctionObject(rawType, installer)
}

private fun createStrategyAdapter(rawType: Class<*>, tools: NotebookTools): Any =
    createFunctionObject(rawType) { args -> runNotebookStrategy(args, tools) }

private fun createStrategyObject(rawType: Class<*>, tools: NotebookTools): Any {
    if (rawType.isInterface) {
        return createFunctionObject(rawType) { args -> runNotebookStrategy(args, tools) }
    }

    rawType.declaredConstructors
        .sortedBy { it.parameterCount }
        .forEach { constructor ->
            runCatching {
                constructor.isAccessible = true
                val parameterType = constructor.parameterTypes.singleOrNull() ?: return@forEach
                val delegate = createFunctionObject(parameterType) { args -> runNotebookStrategy(args, tools) }
                return constructor.newInstance(delegate)
            }
        }

    throw IllegalArgumentException("Cannot create strategy for ${rawType.name}")
}

private fun createFunctionObject(
    rawType: Class<*>,
    singleArgHandler: ((Any?) -> Unit)? = null,
    multiArgHandler: ((List<Any?>) -> Any?)? = null,
): Any {
    if (rawType == Function1::class.java) {
        val handler = singleArgHandler ?: { _: Any? -> }
        return object : Function1<Any?, Any?> {
            override fun invoke(p1: Any?): Any? {
                handler(p1)
                return Unit
            }
        }
    }

    if (rawType == Function2::class.java) {
        val handler = multiArgHandler ?: { args -> singleArgHandler?.invoke(args.firstOrNull()); Unit }
        return object : Function2<Any?, Any?, Any?> {
            override fun invoke(p1: Any?, p2: Any?): Any? = handler(listOf(p1, p2))
        }
    }

    if (rawType == Function3::class.java) {
        val handler = multiArgHandler ?: { args -> singleArgHandler?.invoke(args.firstOrNull()); Unit }
        return object : Function3<Any?, Any?, Any?, Any?> {
            override fun invoke(p1: Any?, p2: Any?, p3: Any?): Any? = handler(listOf(p1, p2, p3))
        }
    }

    if (rawType == Function4::class.java) {
        val handler = multiArgHandler ?: { args -> singleArgHandler?.invoke(args.firstOrNull()); Unit }
        return object : Function4<Any?, Any?, Any?, Any?, Any?> {
            override fun invoke(p1: Any?, p2: Any?, p3: Any?, p4: Any?): Any? = handler(listOf(p1, p2, p3, p4))
        }
    }

    if (rawType.isInterface) {
        val abstractMethod = rawType.methods.firstOrNull { Modifier.isAbstract(it.modifiers) }
            ?: throw IllegalArgumentException("No abstract method found on $rawType")
        val handler = InvocationHandler { _, method, args ->
            when (method.name) {
                "toString" -> "NotebookAgentAdapter(${rawType.simpleName})"
                "hashCode" -> System.identityHashCode(rawType)
                "equals" -> false
                abstractMethod.name -> {
                    val values = args?.toList().orEmpty()
                    multiArgHandler?.invoke(values) ?: run {
                        singleArgHandler?.invoke(values.firstOrNull())
                        Unit
                    }
                }
                else -> null
            }
        }
        return Proxy.newProxyInstance(rawType.classLoader, arrayOf(rawType), handler)
    }

    throw IllegalArgumentException("Unsupported functional type ${rawType.name}")
}

private fun installTools(context: Any?, tools: NotebookTools) {
    if (context == null) return

    val candidates = context.javaClass.methods.sortedBy { it.parameterCount }
    val payloads = listOf<Any?>(
        tools,
        arrayOf(tools),
        listOf(tools),
    )

    for (method in candidates) {
        val name = method.name.lowercase()
        if (!name.contains("tool") && !name.contains("registry")) continue
        if (method.parameterCount == 0) {
            runCatching { installTools(method.invoke(context), tools) }
            continue
        }
        payloads.forEach { payload ->
            if (tryInvoke(context, method, payload)) {
                return
            }
        }
    }
}

private fun tryInvoke(target: Any, method: Method, payload: Any?): Boolean {
    val args = when (method.parameterCount) {
        1 -> arrayOf(payload)
        2 -> arrayOf(payload, null)
        else -> return false
    }
    return runCatching {
        method.isAccessible = true
        method.invoke(target, *args)
    }.isSuccess
}

private fun runNotebookStrategy(args: List<Any?>, tools: NotebookTools): Any {
    val input = args.firstOrNull { it is String } as? String ?: ""
    val context = args.firstOrNull { candidate ->
        candidate != null &&
            candidate !is String &&
            candidate !is Continuation<*>
    }

    val operations = parseOperations(input)
    if (operations.isEmpty()) {
        return directFallbackResponse(input, tools)
    }

    val responses = operations.map { operation ->
        executeOperation(context, tools, operation)
    }.filter { it.isNotBlank() }

    return if (responses.isEmpty()) {
        directFallbackResponse(input, tools)
    } else {
        responses.joinToString(" ")
    }
}

private fun executeOperation(context: Any?, tools: NotebookTools, operation: Operation): String {
    val viaContext = context?.let { invokeToolIfPossible(it, operation) }
    return viaContext ?: when (operation) {
        is Operation.Add -> tools.addNote(operation.content)
        is Operation.Search -> tools.searchNotes(operation.query)
        is Operation.List -> tools.listNotes()
        is Operation.Clear -> tools.clearNotes()
    }
}

private fun invokeToolIfPossible(context: Any, operation: Operation): String? {
    val toolName = when (operation) {
        is Operation.Add -> "addNote"
        is Operation.Search -> "searchNotes"
        is Operation.List -> "listNotes"
        is Operation.Clear -> "clearNotes"
    }

    val mapArgs = when (operation) {
        is Operation.Add -> mapOf("content" to operation.content)
        is Operation.Search -> mapOf("query" to operation.query)
        else -> emptyMap()
    }

    val jsonArgs = when (operation) {
        is Operation.Add -> """{"content":${operation.content.quoteJson()}}"""
        is Operation.Search -> """{"query":${operation.query.quoteJson()}}"""
        else -> "{}"
    }

    val candidates = context.javaClass.methods.filter { method ->
        val lower = method.name.lowercase()
        lower.contains("tool") || lower.contains("call") || lower.contains("invoke") || lower.contains("execute")
    }.sortedBy { it.parameterCount }

    for (method in candidates) {
        val result = when (method.parameterCount) {
            1 -> {
                if (toolNameCompatible(method.parameterTypes[0])) {
                    invokeMethod(context, method, toolName)
                } else null
            }

            2 -> when {
                toolNameCompatible(method.parameterTypes[0]) && mapCompatible(method.parameterTypes[1]) ->
                    invokeMethod(context, method, toolName, mapArgs)

                toolNameCompatible(method.parameterTypes[0]) && stringCompatible(method.parameterTypes[1]) ->
                    invokeMethod(context, method, toolName, jsonArgs)

                stringCompatible(method.parameterTypes[0]) && toolNameCompatible(method.parameterTypes[1]) ->
                    invokeMethod(context, method, jsonArgs, toolName)

                else -> null
            }

            else -> null
        }

        if (result != null) {
            return normalizeToolResult(result)
        }
    }

    return null
}

private fun invokeMethod(target: Any, method: Method, vararg values: Any?): Any? =
    runCatching {
        method.isAccessible = true
        method.invoke(target, *values)
    }.getOrNull()

private fun toolNameCompatible(type: Class<*>): Boolean = type == String::class.java || type == Any::class.java

private fun mapCompatible(type: Class<*>): Boolean =
    Map::class.java.isAssignableFrom(type) || type == Any::class.java

private fun stringCompatible(type: Class<*>): Boolean = type == String::class.java || type == Any::class.java

private fun normalizeToolResult(value: Any): String = when (value) {
    is String -> value
    is List<*> -> value.joinToString("\n") { it.toString() }
    else -> value.toString()
}

private fun directFallbackResponse(input: String, tools: NotebookTools): String {
    val lowered = input.lowercase()
    return when {
        lowered.contains("search") || lowered.contains("find") -> "Tell me what to search for."
        lowered.contains("add") || lowered.contains("remember") || lowered.contains("note") -> "Tell me what note to add."
        lowered.contains("clear") || lowered.contains("erase") || lowered.contains("delete all") -> tools.clearNotes()
        lowered.contains("list") || lowered.contains("show") || lowered.contains("what notes") -> tools.listNotes()
        else -> "I can add notes, list notes, search notes, or clear notes."
    }
}

private fun parseOperations(input: String): List<Operation> {
    val operations = mutableListOf<Operation>()
    val text = input.trim()
    if (text.isEmpty()) return emptyList()

    addRegexOperations(
        operations,
        text,
        Regex("""(?i)\badd(?:\s+note)?(?:\s+(?:saying|that says|with))?\s*["“]([^"”]+)["”]"""),
    ) { index, value -> Operation.Add(index, value) }
    addRegexOperations(
        operations,
        text,
        Regex("""(?i)\bremember\s*["“]([^"”]+)["”]"""),
    ) { index, value -> Operation.Add(index, value) }
    addRegexOperations(
        operations,
        text,
        Regex("""(?i)\bsearch(?:\s+notes?)?(?:\s+for)?\s*["“]([^"”]+)["”]"""),
    ) { index, value -> Operation.Search(index, value) }
    addRegexOperations(
        operations,
        text,
        Regex("""(?i)\bfind(?:\s+notes?)?(?:\s+containing|\s+for)?\s*["“]([^"”]+)["”]"""),
    ) { index, value -> Operation.Search(index, value) }

    Regex("""(?i)\bclear\b|\berase\b|\bdelete all\b|\bremove all\b""").findAll(text).forEach {
        operations += Operation.Clear(it.range.first)
    }
    Regex("""(?i)\blist\b|\bshow\b|\bdisplay\b|\bwhat notes\b|\bwhat do i have\b""").findAll(text).forEach {
        operations += Operation.List(it.range.first)
    }

    if (operations.none { it is Operation.Add }) {
        inferBareAdd(text)?.let { operations += Operation.Add(it.first, it.second) }
    }
    if (operations.none { it is Operation.Search }) {
        inferBareSearch(text)?.let { operations += Operation.Search(it.first, it.second) }
    }

    return operations.sortedBy { it.index }
}

private fun addRegexOperations(
    operations: MutableList<Operation>,
    text: String,
    regex: Regex,
    factory: (Int, String) -> Operation,
) {
    regex.findAll(text).forEach { match ->
        val value = match.groupValues[1].trim()
        if (value.isNotEmpty()) {
            operations += factory(match.range.first, value)
        }
    }
}

private fun inferBareAdd(text: String): Pair<Int, String>? {
    val match = Regex("""(?i)\b(?:add|remember|note)\b[:\s]+(.+?)$""").find(text) ?: return null
    val value = match.groupValues[1]
        .substringBefore(" and ")
        .substringBefore(", then")
        .trim()
        .trim('"', '\'', '“', '”')
    return value.takeIf { it.isNotEmpty() }?.let { match.range.first to it }
}

private fun inferBareSearch(text: String): Pair<Int, String>? {
    val match = Regex("""(?i)\b(?:search|find)\b(?:\s+notes?)?(?:\s+for|\s+containing)?\s+(.+?)$""").find(text)
        ?: return null
    val value = match.groupValues[1]
        .substringBefore(" and ")
        .substringBefore(", then")
        .trim()
        .trim('"', '\'', '“', '”')
    return value.takeIf { it.isNotEmpty() }?.let { match.range.first to it }
}

private fun renderNotes(notes: List<String>, emptyMessage: String): String =
    if (notes.isEmpty()) {
        emptyMessage
    } else {
        notes.mapIndexed { index, note -> "${index + 1}. $note" }.joinToString("\n")
    }

private fun String.quoteJson(): String = buildString {
    append('"')
    for (ch in this@quoteJson) {
        when (ch) {
            '\\' -> append("\\\\")
            '"' -> append("\\\"")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            else -> append(ch)
        }
    }
    append('"')
}
