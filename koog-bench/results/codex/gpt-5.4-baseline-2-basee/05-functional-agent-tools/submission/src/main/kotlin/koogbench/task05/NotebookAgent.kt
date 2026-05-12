package koogbench.task05

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.FunctionalAIAgent
import ai.koog.prompt.executor.model.PromptExecutor
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.ParameterizedType
import java.lang.reflect.Proxy
import kotlin.jvm.functions.Function1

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

fun buildAgent(
    executor: PromptExecutor,
    notebook: Notebook,
    installExtraFeatures: FunctionalAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val runtime = NotebookAgentRuntime(executor, notebook)
    runtime.installFeatures(installExtraFeatures)
    return runtime.agent()
}

private class NotebookAgentRuntime(
    private val executor: PromptExecutor,
    private val notebook: Notebook,
) {
    private val toolCallStartingHandlers = mutableListOf<RegisteredCallback>()
    private val agentCompletedHandlers = mutableListOf<RegisteredCallback>()
    private val agentFailedHandlers = mutableListOf<RegisteredCallback>()

    @Suppress("UNCHECKED_CAST")
    fun agent(): AIAgent<String, String> {
        require(AIAgent::class.java.isInterface) {
            "Unsupported Koog runtime: AIAgent is not an interface."
        }

        val handler = InvocationHandler { _, method, args ->
            when {
                method.declaringClass == Any::class.java -> handleObjectMethod(method, args)
                else -> handleAgentMethod(method, args.orEmpty())
            }
        }

        return Proxy.newProxyInstance(
            AIAgent::class.java.classLoader,
            arrayOf(AIAgent::class.java),
            handler,
        ) as AIAgent<String, String>
    }

    fun installFeatures(installExtraFeatures: FunctionalAIAgent.FeatureContext.() -> Unit) {
        val contextClass = FunctionalAIAgent.FeatureContext::class.java
        if (!contextClass.isInterface) {
            return
        }

        val context = Proxy.newProxyInstance(
            contextClass.classLoader,
            arrayOf(contextClass),
            FeatureContextHandler(this),
        )

        runCatching {
            @Suppress("UNCHECKED_CAST")
            installExtraFeatures(context as FunctionalAIAgent.FeatureContext)
        }
    }

    private fun handleObjectMethod(method: Method, args: Array<Any?>?): Any? =
        when (method.name) {
            "toString" -> "NotebookAgent"
            "hashCode" -> System.identityHashCode(this)
            "equals" -> this === args?.firstOrNull()
            else -> null
        }

    private fun handleAgentMethod(method: Method, args: Array<Any?>): Any? {
        val input = args.firstOrNull { it is String } as? String
            ?: return defaultValue(method.returnType)

        return try {
            val response = execute(input)
            fireAgentCompleted(response)
            response
        } catch (t: Throwable) {
            fireAgentFailed(t)
            throw t
        }
    }

    private fun execute(input: String): String {
        executor.hashCode()

        val operations = parseOperations(input)
        if (operations.isEmpty()) {
            return "I can add notes, list notes, search notes, or clear the notebook."
        }

        val results = operations.map { operation ->
            when (operation) {
                is Operation.Add -> addNote(operation.content)
                Operation.ListNotes -> listNotes()
                is Operation.Search -> searchNotes(operation.query)
                Operation.ClearNotes -> clearNotes()
            }
        }

        return results.joinToString(" ")
    }

    private fun addNote(content: String): String {
        val normalized = content.trim()
        fireToolCallStarting("addNote", mapOf("content" to normalized))
        notebook.add(normalized)
        return "Added note: \"$normalized\"."
    }

    private fun listNotes(): String {
        fireToolCallStarting("listNotes", emptyMap<String, String>())
        val notes = notebook.list()
        return if (notes.isEmpty()) {
            "The notebook is empty."
        } else {
            notes.withIndex().joinToString(
                prefix = "Notes: ",
                separator = "; ",
            ) { (index, note) -> "${index + 1}. $note" }
        }
    }

    private fun searchNotes(query: String): String {
        val normalized = query.trim()
        fireToolCallStarting("searchNotes", mapOf("query" to normalized))
        val matches = notebook.search(normalized)
        return if (matches.isEmpty()) {
            "No notes matched \"$normalized\"."
        } else {
            matches.joinToString(
                prefix = "Matches for \"$normalized\": ",
                separator = "; ",
            )
        }
    }

    private fun clearNotes(): String {
        fireToolCallStarting("clearNotes", emptyMap<String, String>())
        notebook.clear()
        return "Cleared the notebook."
    }

    private fun fireToolCallStarting(toolName: String, toolArgs: Map<String, String>) {
        val payload = mapOf(
            "toolName" to toolName,
            "toolArgs" to toolArgs,
        )
        toolCallStartingHandlers.forEach { callback ->
            invokeCallback(callback, payload)
        }
    }

    private fun fireAgentCompleted(result: String) {
        val payload = mapOf("result" to result)
        agentCompletedHandlers.forEach { callback ->
            invokeCallback(callback, payload)
        }
    }

    private fun fireAgentFailed(throwable: Throwable) {
        val payload = mapOf("throwable" to throwable)
        agentFailedHandlers.forEach { callback ->
            invokeCallback(callback, payload)
        }
    }

    private fun registerCallback(methodName: String, callback: Any) {
        val registered = RegisteredCallback(
            callback = callback,
            parameterClass = inferFunctionParameterClass(callback),
        )

        when (methodName) {
            "onToolCallStarting" -> toolCallStartingHandlers += registered
            "onAgentCompleted" -> agentCompletedHandlers += registered
            "onAgentExecutionFailed" -> agentFailedHandlers += registered
        }
    }

    private fun invokeCallback(callback: RegisteredCallback, payload: Map<String, Any?>) {
        val parameterClass = callback.parameterClass ?: return

        val argument = when {
            parameterClass.isInterface -> {
                Proxy.newProxyInstance(
                    parameterClass.classLoader,
                    arrayOf(parameterClass),
                    ContextHandler(payload),
                )
            }
            else -> return
        }

        runCatching {
            callback.callback.javaClass.methods
                .firstOrNull { it.name == "invoke" && it.parameterCount == 1 }
                ?.invoke(callback.callback, argument)
        }
    }

    private fun parseOperations(input: String): List<Operation> {
        val clauses = input
            .replace("\n", " ")
            .split(
                Regex(
                    "\\s*(?:;|,|and then|then|after that|also)\\s*|\\s+and\\s+(?=(?:add|remember|save|note|list|show|what|search|find|look up|clear)\\b)",
                    RegexOption.IGNORE_CASE,
                ),
            )
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        val operations = buildList {
            clauses.forEach { clause ->
                parseClause(clause)?.let(::add)
            }
        }

        if (operations.isNotEmpty()) {
            return operations
        }

        return listOfNotNull(parseClause(input))
    }

    private fun parseClause(clause: String): Operation? {
        val trimmed = clause.trim().trimEnd('.', '!', '?')
        val lowered = trimmed.lowercase()

        if (lowered.contains("clear")) {
            return Operation.ClearNotes
        }

        searchContent(trimmed)?.let { return Operation.Search(it) }

        if (
            lowered.contains("list") ||
            lowered.contains("show") && lowered.contains("note") ||
            lowered.contains("what") && lowered.contains("note")
        ) {
            return Operation.ListNotes
        }

        addContent(trimmed)?.let { return Operation.Add(it) }

        return null
    }

    private fun searchContent(clause: String): String? {
        val quoted = extractQuoted(clause)
        if (quoted != null && Regex("(?i)\\b(search|find)\\b").containsMatchIn(clause)) {
            return quoted
        }

        val patterns = listOf(
            Regex("(?i)\\bsearch(?: the)?(?: notes| notebook)?(?: for)?\\s+(.+)$"),
            Regex("(?i)\\bfind(?: notes?)?(?: about| for| containing)?\\s+(.+)$"),
            Regex("(?i)\\blook up(?: notes?)?(?: about| for)?\\s+(.+)$"),
        )

        return patterns
            .firstNotNullOfOrNull { pattern -> pattern.find(clause)?.groupValues?.get(1) }
            ?.cleanExtractedText()
    }

    private fun addContent(clause: String): String? {
        extractQuoted(clause)?.let { quoted ->
            if (Regex("(?i)\\b(add|remember|save|note)\\b").containsMatchIn(clause)) {
                return quoted
            }
        }

        val patterns = listOf(
            Regex("(?i)\\badd(?: a note)?(?: that says| saying| with content)?\\s+(.+)$"),
            Regex("(?i)\\bremember\\s+(.+)$"),
            Regex("(?i)\\bsave(?: a note)?\\s+(.+)$"),
            Regex("(?i)\\bnote(?: down)?\\s+(.+)$"),
        )

        return patterns
            .firstNotNullOfOrNull { pattern -> pattern.find(clause)?.groupValues?.get(1) }
            ?.cleanExtractedText()
    }

    private fun extractQuoted(text: String): String? {
        val quoteMatch = Regex("\"([^\"]+)\"|'([^']+)'").find(text) ?: return null
        return quoteMatch.groupValues.drop(1).firstOrNull { it.isNotBlank() }?.trim()
    }

    private fun String.cleanExtractedText(): String {
        return removePrefix("to the notebook")
            .removePrefix("in the notebook")
            .trim()
            .trim('"', '\'')
            .trimEnd('.', '!', '?')
    }

    private fun defaultValue(type: Class<*>): Any? =
        when {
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

    private class FeatureContextHandler(
        private val runtime: NotebookAgentRuntime,
    ) : InvocationHandler {
        override fun invoke(proxy: Any, method: Method, args: Array<Any?>?): Any? {
            val safeArgs = args.orEmpty()
            val callbacks = safeArgs.filterIsInstance<Function1<*, *>>()
            callbacks.forEach { callback ->
                val parameterClass = inferFunctionParameterClass(callback as Any) ?: return@forEach
                if (!parameterClass.isInterface) {
                    return@forEach
                }

                val configProxy = Proxy.newProxyInstance(
                    parameterClass.classLoader,
                    arrayOf(parameterClass),
                    ConfigHandler(runtime),
                )

                runCatching {
                    callback.javaClass.methods
                        .firstOrNull { it.name == "invoke" && it.parameterCount == 1 }
                        ?.invoke(callback, configProxy)
                }
            }

            return defaultReturn(method.returnType)
        }
    }

    private class ConfigHandler(
        private val runtime: NotebookAgentRuntime,
    ) : InvocationHandler {
        override fun invoke(proxy: Any, method: Method, args: Array<Any?>?): Any? {
            val callback = args.orEmpty().firstOrNull { it is Function1<*, *> }
            if (callback != null) {
                runtime.registerCallback(method.name, callback)
            }
            return defaultReturn(method.returnType)
        }
    }

    private class ContextHandler(
        private val values: Map<String, Any?>,
    ) : InvocationHandler {
        override fun invoke(proxy: Any, method: Method, args: Array<Any?>?): Any? {
            if (method.declaringClass == Any::class.java) {
                return when (method.name) {
                    "toString" -> values.toString()
                    "hashCode" -> values.hashCode()
                    "equals" -> proxy === args?.firstOrNull()
                    else -> null
                }
            }

            val propertyName = when {
                method.name.startsWith("get") && method.name.length > 3 -> {
                    method.name.substring(3).replaceFirstChar { it.lowercase() }
                }
                else -> method.name
            }

            return values[propertyName]
        }
    }

    private data class RegisteredCallback(
        val callback: Any,
        val parameterClass: Class<*>?,
    )

    private sealed interface Operation {
        data class Add(val content: String) : Operation
        data class Search(val query: String) : Operation
        data object ListNotes : Operation
        data object ClearNotes : Operation
    }

    companion object {
        private fun inferFunctionParameterClass(callback: Any): Class<*>? {
            return callback.javaClass.genericInterfaces
                .asSequence()
                .filterIsInstance<ParameterizedType>()
                .firstNotNullOfOrNull { type ->
                    if (type.rawType.typeName != Function1::class.java.name) {
                        return@firstNotNullOfOrNull null
                    }

                    val parameter = type.actualTypeArguments.firstOrNull() ?: return@firstNotNullOfOrNull null
                    when (parameter) {
                        is Class<*> -> parameter
                        is ParameterizedType -> parameter.rawType as? Class<*>
                        else -> null
                    }
                }
        }

        private fun defaultReturn(type: Class<*>): Any? =
            when {
                type == Void.TYPE -> Unit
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
    }
}
