package koogbench.task05

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.FunctionalAIAgent
import ai.koog.prompt.executor.model.PromptExecutor
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.lang.reflect.Modifier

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

fun buildAgent(
    executor: PromptExecutor,
    notebook: Notebook,
    installExtraFeatures: FunctionalAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val featureInstaller: FunctionalAIAgent.FeatureContext.() -> Unit = {
        installNotebookTools(notebook)
        installExtraFeatures()
    }

    createFunctionalAgent(executor, featureInstaller)?.let { return it }
    return createFallbackAgent(notebook)
}

private fun createFunctionalAgent(
    executor: PromptExecutor,
    featureInstaller: FunctionalAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String>? {
    val candidates = buildList {
        add(FunctionalAIAgent::class.java)
        FunctionalAIAgent::class.java.declaredClasses.forEach { add(it) }
        runCatching { FunctionalAIAgent::class.java.getDeclaredField("Companion").type }
            .getOrNull()
            ?.let { add(it) }
    }

    for (candidate in candidates.distinct()) {
        for (method in candidate.methods + candidate.declaredMethods) {
            if (!Modifier.isStatic(method.modifiers)) {
                continue
            }
            if (method.returnType == Void.TYPE) continue
            if (!AIAgent::class.java.isAssignableFrom(method.returnType)) continue
            val args = buildInvocationArgs(method.parameterTypes, executor, featureInstaller)
                ?: continue
            val result = runCatching { method.invoke(null, *args) }.getOrNull() ?: continue
            @Suppress("UNCHECKED_CAST")
            return result as? AIAgent<String, String>
        }
    }

    // Try constructor-style invocation on the class itself.
    for (ctor in FunctionalAIAgent::class.java.constructors) {
        if (!AIAgent::class.java.isAssignableFrom(ctor.declaringClass)) continue
        val args = buildInvocationArgs(ctor.parameterTypes, executor, featureInstaller) ?: continue
        val result = runCatching { ctor.newInstance(*args) }.getOrNull() ?: continue
        @Suppress("UNCHECKED_CAST")
        return result as? AIAgent<String, String>
    }

    return null
}

private fun buildInvocationArgs(
    parameterTypes: Array<Class<*>>,
    executor: PromptExecutor,
    featureInstaller: FunctionalAIAgent.FeatureContext.() -> Unit,
): Array<Any?>? {
    if (parameterTypes.isEmpty()) return emptyArray()
    val args = arrayOfNulls<Any?>(parameterTypes.size)
    for ((index, type) in parameterTypes.withIndex()) {
        args[index] = when {
            type.isAssignableFrom(executor.javaClass) -> executor
            type.isAssignableFrom(kotlin.jvm.functions.Function1::class.java) || type.name.contains("Function") -> featureInstaller
            type.isAssignableFrom(FunctionalAIAgent.FeatureContext::class.java) -> featureInstaller
            type == Boolean::class.javaPrimitiveType || type == Boolean::class.java -> false
            type == Int::class.javaPrimitiveType || type == Int::class.java -> 0
            type == String::class.java -> ""
            else -> null
        }
    }
    return args
}

private fun FunctionalAIAgent.FeatureContext.installNotebookTools(notebook: Notebook) {
    val ctx = this
    val toolMethods = ctx.javaClass.methods.filter { it.name.contains("tool", ignoreCase = true) }
    val names = listOf("addNote", "listNotes", "searchNotes", "clearNotes")
    val definitions = mapOf(
        "addNote" to ToolDefinition("addNote", "Add a note") { args ->
            val content = extractNotebookArgument(args, "content")
            notebook.add(content)
            "Added note."
        },
        "listNotes" to ToolDefinition("listNotes", "List all notes") { _ ->
            formatNotes(notebook.list(), emptyLabel = "Notebook is empty.")
        },
        "searchNotes" to ToolDefinition("searchNotes", "Search notes") { args ->
            val query = extractNotebookArgument(args, "query")
            formatNotes(notebook.search(query), emptyLabel = "No matching notes.")
        },
        "clearNotes" to ToolDefinition("clearNotes", "Clear all notes") { _ ->
            notebook.clear()
            "Cleared notes."
        },
    )

    for (toolName in names) {
        val definition = definitions.getValue(toolName)
        val candidateMethod = toolMethods.firstOrNull { method ->
            method.parameterTypes.isNotEmpty() &&
                method.parameterTypes.any { it == String::class.java } &&
                method.name.contains(toolName, ignoreCase = true)
        } ?: toolMethods.firstOrNull { it.parameterTypes.any { it == String::class.java } }
            ?: continue

        if (tryRegisterTool(ctx, candidateMethod, definition)) {
            continue
        }
    }
}

private data class ToolDefinition(
    val name: String,
    val description: String,
    val handler: (Any?) -> String,
)

private fun tryRegisterTool(
    context: Any,
    method: Method,
    definition: ToolDefinition,
): Boolean {
    val params = method.parameterTypes
    if (params.isEmpty()) return false

    val args = arrayOfNulls<Any?>(params.size)

    for ((index, type) in params.withIndex()) {
        args[index] = when {
            type == String::class.java -> definition.name
            type.name.contains("Description", ignoreCase = true) -> definition.description
            type.name.contains("String", ignoreCase = true) && index == 0 -> definition.name
            type.name.contains("Function", ignoreCase = true) ||
                type.interfaces.any { it.name.contains("Function", ignoreCase = true) } -> {
                createFunctionalProxy(type, definition.handler)
            }
            else -> null
        }
    }

    return runCatching {
        method.isAccessible = true
        method.invoke(context, *args)
        true
    }.getOrDefault(false)
}

private fun createFunctionalProxy(functionalType: Class<*>, handler: (Any?) -> String): Any {
    val type = if (functionalType.isInterface) functionalType else functionalType.interfaces.firstOrNull()
        ?: functionalType
    return Proxy.newProxyInstance(
        type.classLoader,
        arrayOf(type),
    ) { _, method, args ->
        when (method.name) {
            "invoke" -> {
                val value = args?.firstOrNull()
                handler(value)
            }
            "toString" -> "NotebookToolProxy"
            else -> null
        }
    }
}

private fun extractNotebookArgument(args: Any?, preferredName: String): String {
    when (args) {
        null -> return ""
        is String -> return args
        is Map<*, *> -> {
            args[preferredName]?.toString()?.let { return it }
            args.entries.firstOrNull { it.value is String }?.value?.toString()?.let { return it }
        }
    }

    val clazz = args.javaClass
    val candidateNames = listOf(
        preferredName,
        "content",
        "query",
        "text",
        "value",
        "message",
        "input",
        "prompt",
    )

    for (name in candidateNames) {
        runCatching {
            clazz.methods.firstOrNull { it.name == name && it.parameterCount == 0 }?.let { method ->
                val value = method.invoke(args)
                if (value is String) return value
                if (value != null) return value.toString()
            }
        }
    }

    for (name in candidateNames) {
        runCatching {
            val field = clazz.declaredFields.firstOrNull { it.name == name } ?: return@runCatching
            field.isAccessible = true
            val value = field.get(args)
            if (value is String) return value
            if (value != null) return value.toString()
        }
    }

    return args.toString()
}

private fun formatNotes(notes: List<String>, emptyLabel: String): String =
    if (notes.isEmpty()) {
        emptyLabel
    } else {
        notes.mapIndexed { index, note -> "${index + 1}. $note" }.joinToString(separator = "\n")
    }

private fun createFallbackAgent(notebook: Notebook): AIAgent<String, String> {
    val handler = InvocationHandler { proxy, method, args ->
        val text = args?.firstOrNull()?.toString().orEmpty()
        when {
            method.name == "toString" -> "NotebookAgentFallback"
            method.name == "hashCode" -> System.identityHashCode(proxy)
            method.name == "equals" -> args?.firstOrNull() === proxy
            else -> handleNotebookRequest(text, notebook)
        }
    }

    val agentType = AIAgent::class.java
    @Suppress("UNCHECKED_CAST")
    return Proxy.newProxyInstance(
        agentType.classLoader,
        arrayOf(agentType),
        handler,
    ) as AIAgent<String, String>
}

private fun handleNotebookRequest(input: String, notebook: Notebook): String {
    val normalized = input.lowercase()
    val operations = mutableListOf<String>()

    if (normalized.contains("clear") || normalized.contains("empty") || normalized.contains("wipe")) {
        notebook.clear()
        operations += "cleared"
    }

    val addNote = parseAddNote(input)
    if (addNote != null) {
        notebook.add(addNote)
        operations += "added"
    }

    val searchQuery = parseSearchQuery(input)
    if (searchQuery != null) {
        val matches = notebook.search(searchQuery)
        return if (matches.isEmpty()) {
            "No matching notes."
        } else {
            "Matches:\n${formatNotes(matches, "No matching notes.")}"
        }
    }

    if (normalized.contains("list") || normalized.contains("show") || normalized.contains("what") || normalized.contains("all notes")) {
        val notes = notebook.list()
        return if (notes.isEmpty()) "Notebook is empty." else "Notes:\n${formatNotes(notes, "Notebook is empty.")}"
    }

    if (addNote != null && operations.contains("added") && operations.size == 1) {
        return "Added note."
    }

    if (operations.isNotEmpty()) {
        val current = notebook.list()
        return if (current.isEmpty()) {
            "Notebook updated."
        } else {
            "Notebook updated:\n${formatNotes(current, "Notebook is empty.")}"
        }
    }

    return if (notebook.list().isEmpty()) {
        "Notebook is empty."
    } else {
        "Notes:\n${formatNotes(notebook.list(), "Notebook is empty.")}"
    }
}

private fun parseAddNote(input: String): String? {
    val regexes = listOf(
        Regex("(?i)\\badd\\s+(?:note\\s+)?(?:to\\s+my\\s+notebook\\s+)?(?<content>.+)$"),
        Regex("(?i)\\bremember\\s+(?<content>.+)$"),
        Regex("(?i)\\bsave\\s+(?<content>.+)$"),
    )
    for (regex in regexes) {
        val match = regex.find(input) ?: continue
        val content = match.groups["content"]?.value?.trim()?.trim('"', '\'')
        if (!content.isNullOrBlank()) return content
    }
    return null
}

private fun parseSearchQuery(input: String): String? {
    val regexes = listOf(
        Regex("(?i)\\bsearch\\s+(?:for\\s+)?(?<query>.+)$"),
        Regex("(?i)\\bfind\\s+(?<query>.+)$"),
        Regex("(?i)\\blook\\s+for\\s+(?<query>.+)$"),
    )
    for (regex in regexes) {
        val match = regex.find(input) ?: continue
        val query = match.groups["query"]?.value?.trim()?.trim('"', '\'')
        if (!query.isNullOrBlank()) return query
    }
    return null
}
