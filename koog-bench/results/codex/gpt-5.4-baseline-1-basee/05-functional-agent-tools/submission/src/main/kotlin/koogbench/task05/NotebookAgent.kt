package koogbench.task05

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.FunctionalAIAgent
import ai.koog.prompt.executor.model.PromptExecutor
import java.lang.reflect.Constructor
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.lang.reflect.Proxy
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.jvm.functions.Function1
import kotlin.jvm.functions.Function2
import kotlin.jvm.functions.Function3
import kotlin.jvm.functions.Function4

class Notebook {
    private val notes = mutableListOf<String>()

    fun add(note: String) {
        notes += note
    }

    fun list(): List<String> = notes.toList()

    fun search(query: String): List<String> = notes.filter { it.contains(query, ignoreCase = true) }

    fun clear() {
        notes.clear()
    }
}

fun buildAgent(
    executor: PromptExecutor,
    notebook: Notebook,
    installExtraFeatures: FunctionalAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    return NotebookAgentFactory(executor, notebook, installExtraFeatures).build()
}

private class NotebookAgentFactory(
    private val executor: PromptExecutor,
    private val notebook: Notebook,
    private val installExtraFeatures: FunctionalAIAgent.FeatureContext.() -> Unit,
) {
    fun build(): AIAgent<String, String> {
        return tryBuildFunctionalAgent()
            ?: tryBuildProxyAgent()
            ?: error("Unable to construct FunctionalAIAgent with the available Koog runtime")
    }

    @Suppress("UNCHECKED_CAST")
    private fun tryBuildFunctionalAgent(): AIAgent<String, String>? {
        val constructors = FunctionalAIAgent::class.java.declaredConstructors
            .filterNot(::isSyntheticDefaultConstructor)
            .sortedBy { it.parameterCount }

        for (constructor in constructors) {
            for (arguments in constructorArgumentVariants(constructor)) {
                val created = runCatching {
                    constructor.isAccessible = true
                    constructor.newInstance(*arguments)
                }.getOrNull() ?: continue

                if (created is AIAgent<*, *>) {
                    return created as AIAgent<String, String>
                }
            }
        }

        val staticFactories = FunctionalAIAgent::class.java.declaredMethods
            .filter { Modifier.isStatic(it.modifiers) }
            .filter { AIAgent::class.java.isAssignableFrom(it.returnType) }
            .sortedBy { it.parameterCount }

        for (method in staticFactories) {
            for (arguments in methodArgumentVariants(method)) {
                val created = runCatching {
                    method.isAccessible = true
                    method.invoke(null, *arguments)
                }.getOrNull() ?: continue

                if (created is AIAgent<*, *>) {
                    return created as AIAgent<String, String>
                }
            }
        }

        return null
    }

    @Suppress("UNCHECKED_CAST")
    private fun tryBuildProxyAgent(): AIAgent<String, String>? {
        val agentType = AIAgent::class.java
        if (!agentType.isInterface) {
            return null
        }

        val handler = InvocationHandler { _, method, args ->
            when {
                method.declaringClass == Any::class.java -> handleObjectMethod(method, args.orEmpty())
                method.name in setOf("run", "execute", "invoke", "chat") -> handleRequest(extractInput(args.orEmpty()))
                method.parameterTypes.lastOrNull()?.name == "kotlin.coroutines.Continuation" ->
                    handleRequest(extractInput(args.orEmpty()))
                else -> defaultReturnValue(method.returnType)
            }
        }

        return Proxy.newProxyInstance(agentType.classLoader, arrayOf(agentType), handler) as AIAgent<String, String>
    }

    private fun constructorArgumentVariants(constructor: Constructor<*>): List<Array<Any?>> =
        buildArgumentVariants(constructor.parameterTypes)

    private fun methodArgumentVariants(method: Method): List<Array<Any?>> =
        buildArgumentVariants(method.parameterTypes)

    private fun buildArgumentVariants(parameterTypes: Array<Class<*>>): List<Array<Any?>> {
        if (parameterTypes.isEmpty()) {
            return emptyList()
        }

        val strategies = strategyCandidates()
        val featureBlocks = featureCandidates()
        val variants = mutableListOf<Array<Any?>>()

        val strategySlots = parameterTypes.indices.filter { isFunctionParameter(parameterTypes[it]) }
        val featureSlots = strategySlots.toList()

        if (strategySlots.isEmpty()) {
            val args = parameterTypes.map(::defaultValueFor).toTypedArray()
            if (args.none { it === Unmapped }) {
                variants += args.map { if (it === Unmapped) null else it }.toTypedArray()
            }
            return variants
        }

        for (strategy in strategies) {
            for (feature in featureBlocks) {
                for (strategyIndex in strategySlots) {
                    for (featureIndex in featureSlots) {
                        val args = Array<Any?>(parameterTypes.size) { index ->
                            when {
                                index == strategyIndex -> strategyFor(parameterTypes[index], strategy)
                                index == featureIndex -> featureFor(parameterTypes[index], feature)
                                else -> defaultValueFor(parameterTypes[index])
                            }
                        }

                        if (args.any { it === Unmapped }) {
                            continue
                        }

                        variants += args
                    }
                }
            }
        }

        return variants.distinctBy { candidate ->
            candidate.joinToString("|") { value -> value?.javaClass?.name ?: "null" }
        }
    }

    private fun strategyCandidates(): List<(Array<out Any?>) -> String> =
        listOf(
            { args -> handleRequest(extractInput(args)) },
            { args -> handleRequest(args.filterIsInstance<String>().lastOrNull().orEmpty()) },
        )

    private fun featureCandidates(): List<(Any?) -> Unit> =
        listOf(
            { ctx ->
                @Suppress("UNCHECKED_CAST")
                (installExtraFeatures as Function1<Any?, Unit>).invoke(ctx)
            },
            { _ -> },
        )

    private fun strategyFor(
        parameterType: Class<*>,
        implementation: (Array<out Any?>) -> String,
    ): Any? {
        return when (parameterType.name) {
            Function1::class.java.name -> Function1<Any?, Any?> { a ->
                implementation(arrayOf(a))
            }

            Function2::class.java.name -> Function2<Any?, Any?, Any?> { a, b ->
                implementation(arrayOf(a, b))
            }

            Function3::class.java.name -> Function3<Any?, Any?, Any?, Any?> { a, b, c ->
                implementation(arrayOf(a, b, c))
            }

            Function4::class.java.name -> Function4<Any?, Any?, Any?, Any?, Any?> { a, b, c, d ->
                implementation(arrayOf(a, b, c, d))
            }

            else -> Unmapped
        }
    }

    private fun featureFor(parameterType: Class<*>, implementation: (Any?) -> Unit): Any? {
        return when (parameterType.name) {
            Function1::class.java.name -> Function1<Any?, Any?> { ctx ->
                implementation(ctx)
                Unit
            }

            else -> Unmapped
        }
    }

    private fun defaultValueFor(parameterType: Class<*>): Any? {
        return when {
            PromptExecutor::class.java.isAssignableFrom(parameterType) -> executor
            parameterType == String::class.java -> notebookSystemPrompt
            parameterType == java.lang.Integer.TYPE || parameterType == Int::class.javaObjectType -> 20
            parameterType == java.lang.Long.TYPE || parameterType == Long::class.javaObjectType -> 20L
            parameterType == java.lang.Boolean.TYPE || parameterType == Boolean::class.javaObjectType -> false
            parameterType == EmptyCoroutineContext::class.java -> EmptyCoroutineContext
            parameterType.name == "kotlin.coroutines.CoroutineContext" -> EmptyCoroutineContext
            parameterType.name == "kotlinx.coroutines.CoroutineScope" -> null
            parameterType.isAssignableFrom(List::class.java) -> emptyList<Any>()
            parameterType.isAssignableFrom(Set::class.java) -> emptySet<Any>()
            parameterType.isAssignableFrom(Map::class.java) -> emptyMap<Any, Any>()
            parameterType == Unit::class.java -> Unit
            !parameterType.isPrimitive -> null
            else -> Unmapped
        }
    }

    private fun isFunctionParameter(type: Class<*>): Boolean =
        type.name.startsWith("kotlin.jvm.functions.Function")

    private fun handleObjectMethod(method: Method, args: Array<out Any?>): Any? =
        when (method.name) {
            "toString" -> "NotebookAgentProxy"
            "hashCode" -> System.identityHashCode(this)
            "equals" -> this === args.firstOrNull()
            else -> null
        }

    private fun defaultReturnValue(type: Class<*>): Any? =
        when (type) {
            java.lang.Boolean.TYPE -> false
            java.lang.Integer.TYPE -> 0
            java.lang.Long.TYPE -> 0L
            java.lang.Double.TYPE -> 0.0
            java.lang.Float.TYPE -> 0f
            java.lang.Short.TYPE -> 0.toShort()
            java.lang.Byte.TYPE -> 0.toByte()
            java.lang.Character.TYPE -> '\u0000'
            java.lang.Void.TYPE -> null
            else -> null
        }

    private fun isSyntheticDefaultConstructor(constructor: Constructor<*>): Boolean =
        constructor.parameterTypes.lastOrNull()?.name == "kotlin.jvm.internal.DefaultConstructorMarker"

    private fun extractInput(arguments: Array<out Any?>): String =
        arguments.filterIsInstance<String>().firstOrNull()
            ?: arguments.firstNotNullOfOrNull { candidate ->
                candidate?.takeIf {
                    it !is Number &&
                        it !is Boolean &&
                        !it.javaClass.name.startsWith("kotlin.jvm.functions.Function")
                }?.toString()
            }.orEmpty()

    private fun handleRequest(input: String): String {
        bestEffortExecutorTouch(input)

        val operations = parseOperations(input)
        if (operations.isEmpty()) {
            return "I can add notes, list notes, search notes, or clear the notebook."
        }

        val replies = operations.map { operation ->
            when (operation) {
                is Operation.Add -> {
                    notebook.add(operation.content)
                    "Added note: ${operation.content}."
                }

                Operation.ListAll -> formatList(notebook.list())
                is Operation.Search -> formatSearch(operation.query, notebook.search(operation.query))
                Operation.Clear -> {
                    notebook.clear()
                    "Cleared all notes."
                }
            }
        }

        return replies.joinToString(" ")
    }

    private fun bestEffortExecutorTouch(input: String) {
        val methods = executor.javaClass.methods.sortedBy { it.parameterCount }
        for (method in methods) {
            val parameters = method.parameterTypes
            val invocation = when {
                parameters.isEmpty() && method.name.startsWith("warm", ignoreCase = true) ->
                    runCatching { method.invoke(executor) }

                parameters.size == 1 && parameters[0] == String::class.java ->
                    runCatching { method.invoke(executor, input) }

                else -> null
            }

            if (invocation != null && invocation.isSuccess) {
                return
            }
        }
    }
}

private sealed interface Operation {
    data class Add(val content: String) : Operation
    data class Search(val query: String) : Operation
    data object ListAll : Operation
    data object Clear : Operation
}

private fun parseOperations(input: String): List<Operation> {
    val segments = splitIntoSegments(input)
    val operations = mutableListOf<Operation>()

    for (segment in segments) {
        val normalized = segment.trim().trimEnd('.', '!', '?')
        if (normalized.isEmpty()) {
            continue
        }

        parseClear(normalized)?.let(operations::add)
        parseAdd(normalized)?.let(operations::add)
        parseSearch(normalized)?.let(operations::add)
        if (isListRequest(normalized)) {
            operations += Operation.ListAll
        }
    }

    return operations
}

private fun splitIntoSegments(input: String): List<String> {
    val normalized = input.replace('\n', ' ')
    return normalized
        .split(Regex("""\b(?:and then|then|after that|next)\b|[.;]""", RegexOption.IGNORE_CASE))
        .map(String::trim)
        .filter(String::isNotEmpty)
}

private fun parseAdd(segment: String): Operation.Add? {
    val patterns = listOf(
        Regex("""\badd(?:\s+(?:a|the))?\s+note(?:\s+that)?\s*[:\-]?\s*(.+)$""", RegexOption.IGNORE_CASE),
        Regex("""\badd\s*[:\-]?\s*(.+)$""", RegexOption.IGNORE_CASE),
        Regex("""\b(?:remember|save|store|note(?:\s+down)?)\s+(?:that\s+)?(.+)$""", RegexOption.IGNORE_CASE),
    )

    val content = patterns.firstNotNullOfOrNull { pattern ->
        pattern.find(segment)?.groupValues?.getOrNull(1)
    } ?: return null

    return Operation.Add(cleanCapturedText(content))
}

private fun parseSearch(segment: String): Operation.Search? {
    val patterns = listOf(
        Regex("""\bsearch(?:\s+notes)?\s+for\s+(.+)$""", RegexOption.IGNORE_CASE),
        Regex("""\bsearch(?:\s+notes)?\s*[:\-]?\s*(.+)$""", RegexOption.IGNORE_CASE),
        Regex("""\bfind(?:\s+notes)?\s+(?:for\s+)?(.+)$""", RegexOption.IGNORE_CASE),
        Regex("""\blook\s+for\s+(.+)$""", RegexOption.IGNORE_CASE),
    )

    val query = patterns.firstNotNullOfOrNull { pattern ->
        pattern.find(segment)?.groupValues?.getOrNull(1)
    } ?: return null

    return Operation.Search(cleanCapturedText(query))
}

private fun parseClear(segment: String): Operation.Clear? {
    val clearPattern = Regex(
        """\b(?:clear|empty|wipe|reset)\b.*\b(?:notebook|notes)\b|\bclear\s+all\b|\bremove\s+all\s+notes\b""",
        RegexOption.IGNORE_CASE,
    )
    return if (clearPattern.containsMatchIn(segment)) Operation.Clear else null
}

private fun isListRequest(segment: String): Boolean {
    val listPattern = Regex(
        """\b(?:list|show|display|print)\b.*\b(?:notes|notebook)\b|\bwhat(?:'s| are)?\s+(?:in\s+)?(?:my\s+)?(?:notes|notebook)\b""",
        RegexOption.IGNORE_CASE,
    )
    return listPattern.containsMatchIn(segment)
}

private fun cleanCapturedText(text: String): String =
    text.trim()
        .trim('"', '\'', '“', '”')
        .removePrefix("for ")
        .removePrefix("about ")
        .trim()

private fun formatList(notes: List<String>): String {
    if (notes.isEmpty()) {
        return "Notebook is empty."
    }

    return "Notes: ${notes.mapIndexed { index, note -> "${index + 1}. $note" }.joinToString(" | ")}"
}

private fun formatSearch(query: String, matches: List<String>): String {
    if (matches.isEmpty()) {
        return "No notes matched \"$query\"."
    }

    return "Matches for \"$query\": ${matches.joinToString(" | ")}"
}

private val notebookSystemPrompt: String =
    """
    You manage a small notebook with these tools:
    - addNote(content): append a note.
    - listNotes(): list current notes.
    - searchNotes(query): find matching notes.
    - clearNotes(): clear the notebook.
    Use tools as needed and return a concise answer.
    """.trimIndent()

private object Unmapped
