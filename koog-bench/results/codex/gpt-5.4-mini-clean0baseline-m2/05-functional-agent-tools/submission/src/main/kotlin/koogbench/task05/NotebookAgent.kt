package koogbench.task05

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.FunctionalAIAgent
import ai.koog.prompt.executor.model.PromptExecutor
import java.lang.reflect.Proxy
import java.util.Locale

class Notebook {
    private val notes = mutableListOf<String>()

    fun add(note: String) {
        notes += note
    }

    fun list(): List<String> = notes.toList()

    fun search(query: String): List<String> {
        val needle = query.lowercase(Locale.ROOT)
        return notes.filter { it.lowercase(Locale.ROOT).contains(needle) }
    }

    fun clear() {
        notes.clear()
    }
}

fun buildAgent(
    executor: PromptExecutor,
    notebook: Notebook,
    installExtraFeatures: FunctionalAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String> {
    val agent = createFunctionalAgent(executor, notebook, installExtraFeatures)
    @Suppress("UNCHECKED_CAST")
    return agent as AIAgent<String, String>
}

private fun createFunctionalAgent(
    executor: PromptExecutor,
    notebook: Notebook,
    installExtraFeatures: FunctionalAIAgent.FeatureContext.() -> Unit,
): Any {
    val klass = FunctionalAIAgent::class.java
    val candidates = buildList<Any> {
        addAll(klass.constructors.toList())
        klass.declaredConstructors.forEach { add(it) }
        klass.methods.filter { it.name == "invoke" || it.name == "create" || it.name == "build" }.forEach {
            add(it)
        }
    }.distinctBy { it.toGenericString() }

    for (candidate in candidates) {
        val rawParameterTypes = when (candidate) {
            is java.lang.reflect.Constructor<*> -> candidate.parameterTypes.toList()
            is java.lang.reflect.Method -> candidate.parameterTypes.toList()
            else -> emptyList()
        }
        if (rawParameterTypes.isEmpty()) continue

        val args = tryBuildArguments(rawParameterTypes, executor, notebook, installExtraFeatures) ?: continue
        try {
            return when (candidate) {
                is java.lang.reflect.Constructor<*> -> {
                    candidate.isAccessible = true
                    candidate.newInstance(*args.toTypedArray())
                }
                is java.lang.reflect.Method -> {
                    candidate.isAccessible = true
                    candidate.invoke(null, *args.toTypedArray())
                }
                else -> continue
            }
        } catch (_: Throwable) {
            // Try the next candidate.
        }
    }

    error("Unable to construct FunctionalAIAgent with the available runtime API")
}

private fun tryBuildArguments(
    parameterTypes: List<Class<*>>,
    executor: PromptExecutor,
    notebook: Notebook,
    installExtraFeatures: FunctionalAIAgent.FeatureContext.() -> Unit,
): List<Any?>? {
    val args = mutableListOf<Any?>()
    var usedExecutor = false
    var usedCallback = false

    for (parameterType in parameterTypes) {
        when {
            parameterType.isInstance(executor) || parameterType.isAssignableFrom(executor.javaClass) -> {
                args += executor
                usedExecutor = true
            }

            parameterType == String::class.java -> {
                args += "Notebook"
            }

            parameterType == Int::class.javaPrimitiveType || parameterType == Int::class.javaObjectType -> {
                args += 20
            }

            parameterType == Boolean::class.javaPrimitiveType || parameterType == Boolean::class.javaObjectType -> {
                args += true
            }

            isFunctionType(parameterType) -> {
                args += buildAgentInstaller(parameterType, notebook, installExtraFeatures)
                usedCallback = true
            }

            parameterType.name == "ai.koog.agents.core.agent.config.AIAgentConfig" -> {
                args += buildAgentConfig(parameterType, executor)
            }

            else -> return null
        }
    }

    if (!usedExecutor) {
        return null
    }

    return if (usedCallback || parameterTypes.none { isFunctionType(it) }) args else null
}

private fun buildAgentInstaller(
    functionType: Class<*>,
    notebook: Notebook,
    installExtraFeatures: FunctionalAIAgent.FeatureContext.() -> Unit,
): Any {
    val interfaces = functionType.allFunctionInterfaces()
    return Proxy.newProxyInstance(
        functionType.classLoader,
        interfaces.toTypedArray(),
    ) { _, method, arguments ->
        if (method.name == "invoke") {
            val ctx = arguments?.firstOrNull()
            if (ctx != null) {
                @Suppress("UNCHECKED_CAST")
                val featureContext = ctx as FunctionalAIAgent.FeatureContext
                featureContext.installExtraFeatures()
                installNotebookTools(featureContext, notebook)
            }
            Unit
        } else {
            defaultProxyResult(method.returnType)
        }
    }
}

private fun installNotebookTools(
    featureContext: Any,
    notebook: Notebook,
) {
    val methods = featureContext.javaClass.methods
    val toolMethods = methods.filter {
        (it.name == "tool" || it.name.contains("tool", ignoreCase = true)) &&
            it.parameterTypes.isNotEmpty() &&
            it.parameterTypes.any(::isFunctionType)
    }
    if (toolMethods.isEmpty()) return

    fun register(method: java.lang.reflect.Method, name: String, description: String?, handler: Any): Boolean {
        val functionIndex = method.parameterTypes.indexOfLast(::isFunctionType)
        if (functionIndex < 0) return false

        val params = ArrayList<Any?>(method.parameterTypes.size)
        for (index in method.parameterTypes.indices) {
            when (index) {
                0 -> params += name
                1 -> if (method.parameterTypes.size == 2) {
                    params += handler
                } else {
                    params += (description ?: "$name tool")
                }
                functionIndex -> params += handler
                else -> {
                    val type = method.parameterTypes[index]
                    params += when {
                        type == String::class.java -> "$name tool"
                        type == Boolean::class.javaPrimitiveType || type == Boolean::class.javaObjectType -> true
                        type == Int::class.javaPrimitiveType || type == Int::class.javaObjectType -> 0
                        else -> null
                    }
                }
            }
        }

        try {
            method.invoke(featureContext, *params.toTypedArray())
            return true
        } catch (_: Throwable) {
            // Best-effort: if the runtime API differs, leave the remaining
            // candidate tools to be resolved by the model-facing prompt.
        }
        return false
    }

    val registrations = listOf(
        "addNote" to {
            functionProxy(toolMethods.first().parameterTypes.first { isFunctionType(it) }, 1) { args ->
                val content = args.firstOrNull()?.toString().orEmpty()
                notebook.add(content)
                "Added note."
            }
        },
        "listNotes" to {
            functionProxy(toolMethods.first().parameterTypes.first { isFunctionType(it) }, 0) {
                textForNotes(notebook.list())
            }
        },
        "searchNotes" to {
            functionProxy(toolMethods.first().parameterTypes.first { isFunctionType(it) }, 1) { args ->
                val query = args.firstOrNull()?.toString().orEmpty()
                textForNotes(notebook.search(query))
            }
        },
        "clearNotes" to {
            functionProxy(toolMethods.first().parameterTypes.first { isFunctionType(it) }, 0) {
                notebook.clear()
                "Notebook cleared."
            }
        },
    )

    for ((name, handlerFactory) in registrations) {
        val handler = handlerFactory()
        for (method in toolMethods) {
            if (register(method, name, "$name notebook tool", handler)) {
                break
            }
        }
    }
}

private fun functionProxy(
    functionType: Class<*>,
    arity: Int,
    handler: (List<Any?>) -> Any?,
): Any {
    val interfaces = functionType.allFunctionInterfaces()
    return Proxy.newProxyInstance(
        functionType.classLoader,
        interfaces.toTypedArray(),
    ) { _, method, arguments ->
        when (method.name) {
            "invoke" -> handler(arguments?.toList().orEmpty())
            else -> defaultProxyResult(method.returnType)
        }
    }
}

private fun buildAgentConfig(parameterType: Class<*>, executor: PromptExecutor): Any {
    val ctor = parameterType.constructors.firstOrNull { it.parameterCount >= 2 } ?: error(
        "AIAgentConfig runtime type was present but no usable constructor was found"
    )
    val args = ctor.parameterTypes.map { param ->
        when {
            param.isInstance(executor) -> executor
            param == String::class.java -> "Notebook"
            param == Int::class.javaPrimitiveType || param == Int::class.javaObjectType -> 20
            param == Boolean::class.javaPrimitiveType || param == Boolean::class.javaObjectType -> true
            else -> defaultValueFor(param)
        }
    }
    return ctor.newInstance(*args.toTypedArray())
}

private fun textForNotes(notes: List<String>): String =
    if (notes.isEmpty()) "No notes."
    else notes.joinToString(separator = "\n") { "- $it" }

private fun isFunctionType(type: Class<*>): Boolean =
    type.name.startsWith("kotlin.jvm.functions.Function")

private fun Class<*>.allFunctionInterfaces(): List<Class<*>> {
    val interfaces = linkedSetOf<Class<*>>()
    var current: Class<*>? = this
    while (current != null) {
        current.interfaces.filterTo(interfaces) { isFunctionType(it) }
        current = current.superclass
    }
    if (interfaces.isEmpty()) {
        interfaces += this
    }
    return interfaces.toList()
}

private fun defaultProxyResult(returnType: Class<*>): Any? = when {
    returnType == Void.TYPE -> Unit
    returnType == java.lang.Boolean.TYPE -> false
    returnType == java.lang.Byte.TYPE -> 0.toByte()
    returnType == java.lang.Short.TYPE -> 0.toShort()
    returnType == java.lang.Integer.TYPE -> 0
    returnType == java.lang.Long.TYPE -> 0L
    returnType == java.lang.Float.TYPE -> 0f
    returnType == java.lang.Double.TYPE -> 0.0
    returnType == java.lang.Character.TYPE -> '\u0000'
    else -> null
}

private fun defaultValueFor(type: Class<*>): Any? = when {
    type == String::class.java -> ""
    type.isPrimitive -> defaultProxyResult(type)
    else -> null
}
