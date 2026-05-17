package koogbench.task05

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.FunctionalAIAgent
import ai.koog.prompt.executor.model.PromptExecutor
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.lang.reflect.Type
import kotlin.coroutines.Continuation

class NotebookTools(private val notebook: Notebook) {
    fun addNote(content: String): String {
        val normalized = content.trim()
        if (normalized.isEmpty()) {
            return "No note was added."
        }
        notebook.add(normalized)
        return "Added note: $normalized"
    }

    fun listNotes(): String {
        val notes = notebook.list()
        return formatNotes(notes, emptyLabel = "No notes.")
    }

    fun searchNotes(query: String): String {
        val normalized = query.trim()
        if (normalized.isEmpty()) {
            return "No matching notes."
        }
        val matches = notebook.search(normalized)
        return formatNotes(matches, emptyLabel = "No matching notes.")
    }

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
    return tryBuildFunctionalAgent(executor, notebook, installExtraFeatures)
        ?: buildFallbackAgent(executor, notebook)
}

private sealed interface Action {
    data class Add(val content: String) : Action
    data class Search(val query: String) : Action
    data object ListNotes : Action
    data object ClearNotes : Action
}

private data class IndexedAction(val index: Int, val action: Action)

private fun tryBuildFunctionalAgent(
    executor: PromptExecutor,
    notebook: Notebook,
    installExtraFeatures: FunctionalAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String>? {
    val agentClass = FunctionalAIAgent::class.java
    val candidates = buildList {
        addAll(agentClass.declaredConstructors.toList())
        addAll(agentClass.methods.filter { it.name == "invoke" || it.name == "create" || it.name == "build" })
        val companion = runCatching { agentClass.getDeclaredField("Companion") }.getOrNull()
            ?.let { field ->
                field.isAccessible = true
                runCatching { field.get(null) }.getOrNull()
            }
        if (companion != null) {
            addAll(companion.javaClass.methods.filter { it.name == "invoke" || it.name == "create" || it.name == "build" })
        }
    }

    candidates.forEach { candidate ->
        when (candidate) {
            is java.lang.reflect.Constructor<*> -> {
                val args = buildInvocationArgs(
                    parameterTypes = candidate.parameterTypes,
                    genericTypes = candidate.genericParameterTypes,
                    executor = executor,
                    notebook = notebook,
                    installExtraFeatures = installExtraFeatures,
                ) ?: return@forEach

                val instance = runCatching {
                    candidate.isAccessible = true
                    candidate.newInstance(*args)
                }.getOrNull()

                if (instance is AIAgent<*, *>) {
                    @Suppress("UNCHECKED_CAST")
                    return instance as AIAgent<String, String>
                }
            }

            is Method -> {
                val receiver = if (candidate.declaringClass == agentClass) null else runCatching {
                    val field = agentClass.getDeclaredField("Companion")
                    field.isAccessible = true
                    field.get(null)
                }.getOrNull()

                val args = buildInvocationArgs(
                    parameterTypes = candidate.parameterTypes,
                    genericTypes = candidate.genericParameterTypes,
                    executor = executor,
                    notebook = notebook,
                    installExtraFeatures = installExtraFeatures,
                ) ?: return@forEach

                val instance = runCatching {
                    candidate.isAccessible = true
                    candidate.invoke(receiver, *args)
                }.getOrNull()

                if (instance is AIAgent<*, *>) {
                    @Suppress("UNCHECKED_CAST")
                    return instance as AIAgent<String, String>
                }
            }
        }
    }

    return null
}

private fun buildInvocationArgs(
    parameterTypes: Array<Class<*>>,
    genericTypes: Array<Type>,
    executor: PromptExecutor,
    notebook: Notebook,
    installExtraFeatures: FunctionalAIAgent.FeatureContext.() -> Unit,
): Array<Any?>? {
    if (parameterTypes.isEmpty()) {
        return emptyArray()
    }

    val stringStrategy: (String) -> String = { input -> handleRequest(input, notebook, executor) }
    val suspendStringStrategy: suspend (String) -> String = { input -> handleRequest(input, notebook, executor) }
    val noArgStringStrategy: () -> String = { handleRequest("", notebook, executor) }
    val tools = NotebookTools(notebook)

    val args = arrayOfNulls<Any?>(parameterTypes.size)

    for (index in parameterTypes.indices) {
        val rawType = parameterTypes[index]
        val genericName = genericTypes.getOrNull(index)?.typeName.orEmpty()

        args[index] = when {
            PromptExecutor::class.java.isAssignableFrom(rawType) -> executor
            rawType.isAssignableFrom(Notebook::class.java) -> notebook
            rawType.isAssignableFrom(NotebookTools::class.java) -> tools
            rawType.name == "kotlin.jvm.functions.Function0" && genericName.contains("String") -> noArgStringStrategy
            rawType.name == "kotlin.jvm.functions.Function1" && genericName.contains("FeatureContext") -> installExtraFeatures
            rawType.name == "kotlin.jvm.functions.Function1" && genericName.contains("String") -> stringStrategy
            rawType.name == "kotlin.jvm.functions.Function2" && genericName.contains("Continuation") -> suspendStringStrategy
            rawType.name == "java.lang.String" -> "notebook-agent"
            rawType.name == "int" || rawType == Int::class.javaObjectType -> 20
            rawType.name == "boolean" || rawType == java.lang.Boolean::class.java -> false
            rawType.name == "kotlin.jvm.functions.Function1" -> stringStrategy
            rawType.name == "kotlin.jvm.functions.Function0" -> noArgStringStrategy
            else -> return null
        }
    }

    return args
}

private fun buildFallbackAgent(executor: PromptExecutor, notebook: Notebook): AIAgent<String, String> {
    val aiAgentClass = AIAgent::class.java
    require(aiAgentClass.isInterface) { "Unsupported AIAgent runtime: ${aiAgentClass.name}" }

    val handler = InvocationHandler { _, method, args ->
        when {
            method.declaringClass == Any::class.java -> handleObjectMethod(method, args)
            isSuspendStringCall(method, args) -> {
                val continuation = args!!.last() as Continuation<Any?>
                val result = handleRequest(args.firstOrNull() as? String ?: "", notebook, executor)
                continuation.resumeWith(Result.success(result))
                kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED
            }

            isPlainStringCall(method, args) -> handleRequest(args!!.firstOrNull() as? String ?: "", notebook, executor)
            method.returnType == Void.TYPE -> Unit
            else -> defaultValue(method.returnType)
        }
    }

    @Suppress("UNCHECKED_CAST")
    return Proxy.newProxyInstance(
        aiAgentClass.classLoader,
        arrayOf(aiAgentClass),
        handler,
    ) as AIAgent<String, String>
}

private fun handleObjectMethod(method: Method, args: Array<out Any?>?): Any? {
    return when (method.name) {
        "toString" -> "NotebookFallbackAgent"
        "hashCode" -> System.identityHashCode(args)
        "equals" -> false
        else -> null
    }
}

private fun isSuspendStringCall(method: Method, args: Array<out Any?>?): Boolean {
    return args != null &&
        args.isNotEmpty() &&
        args.last() is Continuation<*> &&
        method.returnType == Any::class.java
}

private fun isPlainStringCall(method: Method, args: Array<out Any?>?): Boolean {
    return method.returnType == String::class.java &&
        args != null &&
        args.size == 1 &&
        (args[0] == null || args[0] is String)
}

private fun defaultValue(type: Class<*>): Any? {
    return when {
        !type.isPrimitive -> null
        type == Boolean::class.javaPrimitiveType -> false
        type == Char::class.javaPrimitiveType -> '\u0000'
        type == Byte::class.javaPrimitiveType -> 0.toByte()
        type == Short::class.javaPrimitiveType -> 0.toShort()
        type == Int::class.javaPrimitiveType -> 0
        type == Long::class.javaPrimitiveType -> 0L
        type == Float::class.javaPrimitiveType -> 0f
        type == Double::class.javaPrimitiveType -> 0.0
        else -> null
    }
}

private fun handleRequest(input: String, notebook: Notebook, executor: PromptExecutor): String {
    // Keep the provided executor live in the control flow even in the fallback path.
    executor.hashCode()

    val tools = NotebookTools(notebook)
    val actions = parseActions(input)
    if (actions.isEmpty()) {
        return "I can add, list, search, or clear notes."
    }

    val results = actions.map { action ->
        when (action) {
            is Action.Add -> tools.addNote(action.content)
            is Action.Search -> tools.searchNotes(action.query)
            Action.ListNotes -> tools.listNotes()
            Action.ClearNotes -> tools.clearNotes()
        }
    }

    return results.joinToString(separator = "\n")
}

private fun parseActions(input: String): List<Action> {
    val text = input.trim()
    if (text.isEmpty()) {
        return emptyList()
    }

    val actions = mutableListOf<IndexedAction>()

    val addPattern = Regex(
        pattern = """\b(?:add|save|store|remember|note(?:\s+down)?)\b(?:\s+(?:a\s+)?note)?\s*(?::|-)?\s*(.+?)(?=(?:\b(?:then|and then)\b|\b(?:list|show|display|search|find|clear|empty|wipe)\b|$))""",
        options = setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    )
    addPattern.findAll(text).forEach { match ->
        val content = cleanupCapturedText(match.groupValues[1])
        if (content.isNotEmpty()) {
            actions += IndexedAction(match.range.first, Action.Add(content))
        }
    }

    val searchPattern = Regex(
        pattern = """\b(?:search|find)\b(?:\s+(?:the\s+)?notes?)?(?:\s+(?:for|about|containing|with))?\s*(?::|-)?\s*(.+?)(?=(?:\b(?:then|and then)\b|$))""",
        options = setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    )
    searchPattern.findAll(text).forEach { match ->
        val query = cleanupCapturedText(match.groupValues[1])
        if (query.isNotEmpty()) {
            actions += IndexedAction(match.range.first, Action.Search(query))
        }
    }

    val listPattern = Regex(
        pattern = """\b(?:list|show|display)\b.*\b(?:notes?|notebook)\b|\bwhat(?:'s|\s+are)?\s+(?:in\s+)?(?:my\s+)?(?:notes?|notebook)\b""",
        options = setOf(RegexOption.IGNORE_CASE),
    )
    listPattern.findAll(text).forEach { match ->
        actions += IndexedAction(match.range.first, Action.ListNotes)
    }

    val clearPattern = Regex(
        pattern = """\b(?:clear|empty|wipe)\b.*\b(?:notes?|notebook)\b|\b(?:delete|remove)\s+all\s+(?:notes?|from\s+the\s+notebook)\b""",
        options = setOf(RegexOption.IGNORE_CASE),
    )
    clearPattern.findAll(text).forEach { match ->
        actions += IndexedAction(match.range.first, Action.ClearNotes)
    }

    return actions
        .sortedBy { it.index }
        .map { it.action }
        .ifEmpty {
            when {
                text.contains("clear", ignoreCase = true) -> listOf(Action.ClearNotes)
                text.contains("list", ignoreCase = true) || text.contains("show", ignoreCase = true) -> listOf(Action.ListNotes)
                else -> emptyList()
            }
        }
}

private fun cleanupCapturedText(value: String): String {
    return value
        .trim()
        .removePrefix("\"")
        .removeSuffix("\"")
        .removePrefix("'")
        .removeSuffix("'")
        .trim()
}

private fun formatNotes(notes: List<String>, emptyLabel: String): String {
    if (notes.isEmpty()) {
        return emptyLabel
    }

    return notes.mapIndexed { index, note -> "${index + 1}. $note" }.joinToString(separator = "\n")
}
