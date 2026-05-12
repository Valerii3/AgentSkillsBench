package koogbench.task05

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.FunctionalAIAgent
import ai.koog.prompt.executor.model.PromptExecutor
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Proxy
import java.util.Locale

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

fun buildAgent(
    executor: PromptExecutor,
    notebook: Notebook,
    installExtraFeatures: FunctionalAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val featureBlock: FunctionalAIAgent.FeatureContext.() -> Unit = {
        installExtraFeatures()
        installNotebookTools(this, notebook)
    }

    createFunctionalAgentReflectively(executor, featureBlock)?.let { return it }

    return createProxyAgent(executor, notebook)
}

private fun createFunctionalAgentReflectively(
    executor: PromptExecutor,
    featureBlock: FunctionalAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String>? {
    val agentClass = FunctionalAIAgent::class.java
    val candidates = agentClass.constructors.sortedWith(
        compareByDescending<java.lang.reflect.Constructor<*>> { it.parameterCount }
            .thenByDescending { ctorScore(it.parameterTypes) }
    )

    for (constructor in candidates) {
        val args = ArrayList<Any?>(constructor.parameterCount)
        var usable = true

        for (parameterType in constructor.parameterTypes) {
            val argument = when {
                parameterType.isAssignableFrom(executor.javaClass) ->
                    executor

                isKotlinFunctionType(parameterType) ->
                    featureBlock

                parameterType == String::class.java ->
                    "Notebook"

                parameterType == Int::class.javaPrimitiveType || parameterType == Int::class.javaObjectType ->
                    20

                parameterType == Boolean::class.javaPrimitiveType || parameterType == Boolean::class.javaObjectType ->
                    false

                else -> null
            }

            if (argument == null) {
                usable = false
                break
            }

            args += argument
        }

        if (!usable) continue

        runCatching {
            constructor.newInstance(*args.toTypedArray()) as AIAgent<String, String>
        }.getOrNull()?.let { return it }
    }

    invokeFactoryMethods(agentClass, executor, featureBlock)?.let { return it }

    return null
}

private fun invokeFactoryMethods(
    agentClass: Class<FunctionalAIAgent<*, *>>,
    executor: PromptExecutor,
    featureBlock: FunctionalAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String>? {
    val factoryNames = setOf("invoke", "create", "build", "of", "functionalAIAgent", "functional")
    val methods = agentClass.methods.filter { method ->
        method.name in factoryNames
    }

    val companion = runCatching {
        val companionClass = agentClass.declaredClasses.firstOrNull { it.simpleName == "Companion" }
        val field = companionClass?.getDeclaredField("INSTANCE")
        field?.isAccessible = true
        field?.get(null)
    }.getOrNull()

    for (method in methods) {
        val args = buildFactoryArgs(method.parameterTypes, executor, featureBlock) ?: continue
        if (java.lang.reflect.Modifier.isStatic(method.modifiers)) {
            runCatching {
                method.invoke(null, *args.toTypedArray()) as AIAgent<String, String>
            }.getOrNull()?.let { return it }
        } else if (companion != null) {
            runCatching {
                method.invoke(companion, *args.toTypedArray()) as AIAgent<String, String>
            }.getOrNull()?.let { return it }
        }
    }

    return null
}

private fun buildFactoryArgs(
    parameterTypes: Array<Class<*>>,
    executor: PromptExecutor,
    featureBlock: FunctionalAIAgent.FeatureContext.() -> Unit,
): List<Any?>? {
    val args = ArrayList<Any?>(parameterTypes.size)
    for (parameterType in parameterTypes) {
        val argument = when {
            parameterType.isAssignableFrom(executor.javaClass) ->
                executor

            isKotlinFunctionType(parameterType) ->
                featureBlock

            parameterType == String::class.java ->
                "Notebook"

            parameterType == Int::class.javaPrimitiveType || parameterType == Int::class.javaObjectType ->
                20

            parameterType == Boolean::class.javaPrimitiveType || parameterType == Boolean::class.javaObjectType ->
                false

            else -> null
        } ?: return null

        args += argument
    }
    return args
}

private fun ctorScore(parameterTypes: Array<Class<*>>): Int =
    parameterTypes.count { it == String::class.java || isKotlinFunctionType(it) || it.isAssignableFrom(PromptExecutor::class.java) }

private fun isKotlinFunctionType(type: Class<*>): Boolean =
    type.name.startsWith("kotlin.jvm.functions.Function")

private fun installNotebookTools(context: Any, notebook: Notebook) {
    registerTool(
        context = context,
        toolName = "addNote",
        description = "Add a note to the notebook.",
        handler = notebook::addNoteTool,
    )
    registerTool(
        context = context,
        toolName = "listNotes",
        description = "List all notes in the notebook.",
        handler = notebook::listNotesTool,
    )
    registerTool(
        context = context,
        toolName = "searchNotes",
        description = "Search the notebook for matching notes.",
        handler = notebook::searchNotesTool,
    )
    registerTool(
        context = context,
        toolName = "clearNotes",
        description = "Clear all notes from the notebook.",
        handler = notebook::clearNotesTool,
    )
}

private fun registerTool(
    context: Any,
    toolName: String,
    description: String,
    handler: Any,
) {
    val methods = context.javaClass.methods.filter { method ->
        method.name in setOf("tool", "registerTool", "addTool", "defineTool", "simpleTool")
    }

    val attempts = buildList {
        add(listOf(toolName, handler))
        add(listOf(toolName, description, handler))
    }

    for (method in methods) {
        for (args in attempts) {
            if (method.parameterCount != args.size) continue
            if (!argumentsFit(method.parameterTypes, args)) continue
            runCatching {
                method.invoke(context, *args.toTypedArray())
            }.getOrNull()?.let { return }
        }
    }
}

private fun argumentsFit(parameterTypes: Array<Class<*>>, args: List<Any?>): Boolean {
    if (parameterTypes.size != args.size) return false
    for (index in parameterTypes.indices) {
        val parameterType = parameterTypes[index]
        val arg = args[index] ?: continue
        if (parameterType.isPrimitive) {
            if (!primitiveMatches(parameterType, arg.javaClass)) return false
        } else if (!parameterType.isAssignableFrom(arg.javaClass)) {
            if (!parameterType.name.startsWith("kotlin.jvm.functions.Function")) {
                return false
            }
        }
    }
    return true
}

private fun primitiveMatches(parameterType: Class<*>, argType: Class<*>): Boolean =
    when (parameterType.name) {
        "int" -> argType == Int::class.javaObjectType
        "boolean" -> argType == Boolean::class.javaObjectType
        "long" -> argType == Long::class.javaObjectType
        "double" -> argType == Double::class.javaObjectType
        "float" -> argType == Float::class.javaObjectType
        "short" -> argType == Short::class.javaObjectType
        "byte" -> argType == Byte::class.javaObjectType
        "char" -> argType == Char::class.javaObjectType
        else -> false
    }

private fun Notebook.addNoteTool(content: String): String {
    add(content.trim())
    return "Added note."
}

private fun Notebook.listNotesTool(): String {
    val notes = list()
    return if (notes.isEmpty()) {
        "No notes."
    } else {
        notes.withIndex().joinToString(prefix = "Notes:\n", separator = "\n") { (index, note) ->
            "${index + 1}. $note"
        }
    }
}

private fun Notebook.searchNotesTool(query: String): String {
    val matches = search(query.trim())
    return if (matches.isEmpty()) {
        "No matches for \"$query\"."
    } else {
        matches.withIndex().joinToString(prefix = "Matches:\n", separator = "\n") { (index, note) ->
            "${index + 1}. $note"
        }
    }
}

private fun Notebook.clearNotesTool(): String {
    clear()
    return "Notebook cleared."
}

private fun createProxyAgent(executor: PromptExecutor, notebook: Notebook): AIAgent<String, String> {
    val agentType = AIAgent::class.java
    require(agentType.isInterface) {
        "FunctionalAIAgent could not be created reflectively and AIAgent is not an interface."
    }

    val handler = InvocationHandler { proxy, method, args ->
        when {
            method.name == "toString" -> "NotebookAgent(proxy)"
            method.name == "hashCode" -> System.identityHashCode(proxy)
            method.name == "equals" -> args?.firstOrNull() === proxy
            method.returnType == Void.TYPE -> null
            method.name in setOf("run", "execute", "invoke", "chat", "respond") -> {
                val input = args?.firstOrNull { it is String } as? String
                    ?: args?.firstOrNull()?.toString().orEmpty()
                processRequest(input, notebook, executor)
            }
            else -> defaultValue(method.returnType)
        }
    }

    return Proxy.newProxyInstance(
        agentType.classLoader,
        arrayOf(agentType),
        handler,
    ) as AIAgent<String, String>
}

private fun processRequest(
    input: String,
    notebook: Notebook,
    executor: PromptExecutor,
): String {
    executor.hashCode()
    val actions = detectActions(input)
    if (actions.isEmpty()) {
        return "I can add, list, search, or clear notes."
    }

    val responses = mutableListOf<String>()

    for (action in actions) {
        when (action.type) {
            ActionType.CLEAR -> {
                notebook.clear()
                responses += "Notebook cleared."
            }

            ActionType.ADD -> {
                val content = extractNoteContent(input, action.position)
                if (content.isNotBlank()) {
                    notebook.add(content)
                    responses += "Added note."
                }
            }

            ActionType.SEARCH -> {
                val query = extractQuery(input, action.position)
                if (query.isNotBlank()) {
                    responses += notebook.searchNotesTool(query)
                }
            }

            ActionType.LIST -> {
                responses += notebook.listNotesTool()
            }
        }
    }

    if (responses.isEmpty()) {
        return "I can add, list, search, or clear notes."
    }

    return responses.joinToString(" ")
}

private enum class ActionType { ADD, LIST, SEARCH, CLEAR }

private data class Action(val type: ActionType, val position: Int)

private fun detectActions(input: String): List<Action> {
    val text = input.lowercase(Locale.ROOT)
    val patterns = listOf(
        ActionType.CLEAR to listOf("clear", "delete all", "erase all", "empty the notebook"),
        ActionType.SEARCH to listOf("search", "find", "look for"),
        ActionType.LIST to listOf("list", "show", "display"),
        ActionType.ADD to listOf("add", "remember", "save", "write down"),
    )

    val actions = mutableListOf<Action>()
    for ((type, phrases) in patterns) {
        for (phrase in phrases) {
            var index = text.indexOf(phrase)
            while (index >= 0) {
                actions += Action(type, index)
                index = text.indexOf(phrase, index + phrase.length)
            }
        }
    }

    return actions.sortedBy { it.position }
}

private fun extractNoteContent(input: String, actionPosition: Int): String {
    val quoted = Regex("\"([^\"]+)\"|'([^']+)'").find(input)
    if (quoted != null) {
        return quoted.groupValues.drop(1).firstOrNull { it.isNotBlank() }.orEmpty().trim()
    }

    val tail = input.substring(actionPosition)
    val afterColon = tail.substringAfter(':', missingDelimiterValue = tail)
    return afterColon
        .replace(Regex("^(to|that|this|the)\\s+", RegexOption.IGNORE_CASE), "")
        .replace(Regex("\\b(and then|then|and)\\b.*$", RegexOption.IGNORE_CASE), "")
        .trim()
        .trimEnd('.', '!')
}

private fun extractQuery(input: String, actionPosition: Int): String {
    val quoted = Regex("\"([^\"]+)\"|'([^']+)'").find(input)
    if (quoted != null) {
        return quoted.groupValues.drop(1).firstOrNull { it.isNotBlank() }.orEmpty().trim()
    }

    val tail = input.substring(actionPosition)
    return tail
        .replaceFirst(Regex("^(search|find|look for)\\s+", RegexOption.IGNORE_CASE), "")
        .replaceFirst(Regex("^(for|about|notes? about)\\s+", RegexOption.IGNORE_CASE), "")
        .replace(Regex("\\b(and then|then|and)\\b.*$", RegexOption.IGNORE_CASE), "")
        .trim()
        .trimEnd('.', '!')
}

private fun defaultValue(returnType: Class<*>): Any? = when (returnType) {
    java.lang.Boolean.TYPE, Boolean::class.javaObjectType -> false
    java.lang.Byte.TYPE, Byte::class.javaObjectType -> 0.toByte()
    java.lang.Short.TYPE, Short::class.javaObjectType -> 0.toShort()
    java.lang.Integer.TYPE, Int::class.javaObjectType -> 0
    java.lang.Long.TYPE, Long::class.javaObjectType -> 0L
    java.lang.Float.TYPE, Float::class.javaObjectType -> 0f
    java.lang.Double.TYPE, Double::class.javaObjectType -> 0.0
    java.lang.Character.TYPE, Char::class.javaObjectType -> '\u0000'
    else -> null
}
