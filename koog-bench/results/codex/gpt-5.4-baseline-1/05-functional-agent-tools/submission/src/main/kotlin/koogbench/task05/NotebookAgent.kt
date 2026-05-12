package koogbench.task05

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.FunctionalAIAgent
import ai.koog.prompt.executor.model.PromptExecutor
import java.lang.reflect.Method
import java.lang.reflect.Modifier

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
    val featureInstaller: (Any) -> Unit = { context ->
        installNotebookSystemPrompt(context)
        invokeInstallExtraFeatures(context, installExtraFeatures)
        registerNotebookTools(context, notebook)
    }

    val agent = instantiateFunctionalAgent(executor, featureInstaller)
    @Suppress("UNCHECKED_CAST")
    return agent as AIAgent<String, String>
}

private fun instantiateFunctionalAgent(
    executor: PromptExecutor,
    featureInstaller: (Any) -> Unit,
): Any {
    val klass = FunctionalAIAgent::class.java

    tryInstantiateFunctionalAgent(klass, executor, featureInstaller, requireInstaller = true)?.let { return it }
    tryInstantiateFunctionalAgent(klass, executor, featureInstaller, requireInstaller = false)?.let { agent ->
        invokeFeatureInstaller(agent, featureInstaller)
        return agent
    }

    // Prefer factory methods if the library exposes them.
    val companion = runCatching { klass.getField("Companion").get(null) }.getOrNull()
    if (companion != null) {
        invokeFactoryLike(companion, executor, featureInstaller, requireInstaller = true)?.let { return it }
        invokeFactoryLike(companion, executor, featureInstaller, requireInstaller = false)?.let { agent ->
            invokeFeatureInstaller(agent, featureInstaller)
            return agent
        }
    }

    invokeFactoryLike(klass, executor, featureInstaller, requireInstaller = true)?.let { return it }
    invokeFactoryLike(klass, executor, featureInstaller, requireInstaller = false)?.let { agent ->
        invokeFeatureInstaller(agent, featureInstaller)
        return agent
    }

    // Fall back to constructors.
    error("Unable to instantiate FunctionalAIAgent with the available Koog runtime API")
}

private fun invokeFactoryLike(
    target: Any,
    executor: PromptExecutor,
    featureInstaller: (Any) -> Unit,
    requireInstaller: Boolean,
): Any? {
    val methods = methodsOf(target)
        .filter { it.name.equals("invoke", true) || it.name.equals("create", true) || it.name.equals("build", true) || it.name.contains("agent", true) }
        .sortedWith(compareByDescending<Method> { it.parameterCount })

    for (method in methods) {
        if (target is Class<*> && !Modifier.isStatic(method.modifiers)) continue
        val args = buildArguments(method.parameterTypes, executor, featureInstaller, requireInstaller)
        if (args != null) {
            val instance = if (Modifier.isStatic(method.modifiers)) null else target
            val result = runCatching {
                method.isAccessible = true
                method.invoke(instance, *args)
            }.getOrNull()
            if (result != null) {
                return result
            }
        }
    }
    return null
}

private fun tryInstantiateFunctionalAgent(
    klass: Class<*>,
    executor: PromptExecutor,
    featureInstaller: (Any) -> Unit,
    requireInstaller: Boolean,
): Any? {
    val constructors = klass.constructors.sortedWith(compareByDescending<java.lang.reflect.Constructor<*>> { it.parameterCount })
    for (ctor in constructors) {
        val args = buildArguments(ctor.parameterTypes, executor, featureInstaller, requireInstaller)
        if (args != null) {
            val result = runCatching {
                ctor.isAccessible = true
                ctor.newInstance(*args)
            }.getOrNull()
            if (result != null) {
                return result
            }
        }
    }
    return null
}

private fun methodsOf(target: Any): Sequence<Method> =
    when (target) {
        is Class<*> -> target.methods.asSequence()
        else -> target.javaClass.methods.asSequence()
    }

private fun buildArguments(
    parameterTypes: Array<Class<*>>,
    executor: PromptExecutor,
    featureInstaller: (Any) -> Unit,
    requireInstaller: Boolean,
): Array<Any?>? {
    if (parameterTypes.isEmpty()) return emptyArray()

    val args = arrayOfNulls<Any>(parameterTypes.size)
    var usedExecutor = false
    var usedInstaller = false

    for ((index, type) in parameterTypes.withIndex()) {
        when {
            type.isInstance(executor) || type.isAssignableFrom(executor.javaClass) || type.name == PromptExecutor::class.java.name -> {
                args[index] = executor
                usedExecutor = true
            }

            isFunctionType(type) -> {
                args[index] = featureInstaller
                usedInstaller = true
            }

            type == String::class.java -> {
                args[index] = defaultNotebookSystemPrompt()
            }

            type.name.endsWith("AIAgentConfig") -> {
                args[index] = defaultAIAgentConfigOrNull() ?: return null
            }

            type.isPrimitive -> return null

            else -> return null
        }
    }

    if (parameterTypes.any { it.name == PromptExecutor::class.java.name } && !usedExecutor) return null
    if (parameterTypes.any { isFunctionType(it) } && !usedInstaller) {
        if (requireInstaller) return null
    }
    return args
}

private fun buildInstallerArguments(
    parameterTypes: Array<Class<*>>,
    featureInstaller: (Any) -> Unit,
): Array<Any?>? {
    if (parameterTypes.isEmpty()) return emptyArray()

    val args = arrayOfNulls<Any>(parameterTypes.size)
    var usedInstaller = false

    for ((index, type) in parameterTypes.withIndex()) {
        when {
            isFunctionType(type) -> {
                args[index] = featureInstaller
                usedInstaller = true
            }

            type == String::class.java -> args[index] = defaultNotebookSystemPrompt()

            !type.isPrimitive -> args[index] = null

            else -> return null
        }
    }

    if (parameterTypes.any { isFunctionType(it) } && !usedInstaller) return null
    return args
}

private fun isFunctionType(type: Class<*>): Boolean {
    val name = type.name
    return name.startsWith("kotlin.jvm.functions.Function") || name.contains("Function")
}

private fun invokeFeatureInstaller(target: Any, featureInstaller: (Any) -> Unit) {
    val candidateMethods = target.javaClass.methods
        .asSequence()
        .filter { it.name.contains("feature", true) || it.name.contains("install", true) }
        .sortedWith(compareByDescending<Method> { it.parameterCount })

    for (method in candidateMethods) {
        val args = buildInstallerArguments(method.parameterTypes, featureInstaller)
        if (args != null) {
            runCatching {
                method.isAccessible = true
                method.invoke(target, *args)
            }.onSuccess { return }
        }
    }
}

private fun installNotebookSystemPrompt(context: Any) {
    val prompt = defaultNotebookSystemPrompt()
    invokeFirstStringMethod(
        target = context,
        methodNames = listOf("systemPrompt", "system", "instructions", "instruction", "prompt"),
        value = prompt,
    )
}

private fun defaultNotebookSystemPrompt(): String = """
    You manage a small notebook.
    Use tools when the user asks to add, list, search, or clear notes.
    Keep the final answer short and natural.
""".trimIndent()

private fun invokeInstallExtraFeatures(
    context: Any,
    installExtraFeatures: FunctionalAIAgent.FeatureContext.() -> Unit,
) {
    if (context is FunctionalAIAgent.FeatureContext) {
        context.installExtraFeatures()
    }
}

private fun registerNotebookTools(context: Any, notebook: Notebook) {
    registerTool(
        context = context,
        toolName = "addNote",
        description = "Append a note to the notebook.",
        callback = { content: String ->
            notebook.add(content)
            "Added note."
        },
    )
    registerTool(
        context = context,
        toolName = "listNotes",
        description = "List all notes in the notebook.",
        callback = {
            formatNotes(notebook.list(), emptyMessage = "Notebook is empty.")
        },
    )
    registerTool(
        context = context,
        toolName = "searchNotes",
        description = "Search notes by a query string.",
        callback = { query: String ->
            formatNotes(
                notebook.search(query),
                emptyMessage = "No matching notes.",
            )
        },
    )
    registerTool(
        context = context,
        toolName = "clearNotes",
        description = "Clear all notes from the notebook.",
        callback = {
            notebook.clear()
            "Notebook cleared."
        },
    )
}

private fun registerTool(
    context: Any,
    toolName: String,
    description: String,
    callback: Any,
) {
    val methods = context.javaClass.methods.asSequence()
        .filter { it.name.equals("tool", true) || it.name.contains("tool", true) || it.name.contains("register", true) }
        .sortedWith(compareByDescending<Method> { it.parameterCount })

    val candidates = buildList {
        add(arrayOf(toolName, callback))
        add(arrayOf(toolName, description, callback))
        add(arrayOf(toolName, description, "", callback))
    }

    for (method in methods) {
        for (candidate in candidates) {
            if (method.parameterCount != candidate.size) continue
            if (!matchesParameters(method.parameterTypes, candidate)) continue
            val result = runCatching {
                method.isAccessible = true
                method.invoke(context, *candidate)
            }.getOrNull()
            if (result != null || method.returnType == Void.TYPE) {
                return
            }
        }
    }

    error("Unable to register tool '$toolName' on the FunctionalAIAgent feature context")
}

private fun matchesParameters(parameterTypes: Array<Class<*>>, args: Array<Any?>): Boolean {
    if (parameterTypes.size != args.size) return false
    return parameterTypes.indices.all { index ->
        val param = parameterTypes[index]
        val arg = args[index]
        arg == null || param.isInstance(arg) || param.isAssignableFrom(arg.javaClass) || param == String::class.java
    }
}

private fun invokeFirstStringMethod(target: Any, methodNames: List<String>, value: String) {
    for (name in methodNames) {
        for (method in target.javaClass.methods) {
            if (!method.name.equals(name, true)) continue
            if (method.parameterCount != 1) continue
            if (method.parameterTypes[0] != String::class.java && !method.parameterTypes[0].isAssignableFrom(String::class.java)) continue
            runCatching {
                method.isAccessible = true
                method.invoke(target, value)
            }.onSuccess { return }
        }
    }
}

private fun formatNotes(notes: List<String>, emptyMessage: String): String =
    if (notes.isEmpty()) {
        emptyMessage
    } else {
        notes.joinToString(separator = "\n") { note ->
            "- $note"
        }
    }

private fun defaultAIAgentConfigOrNull(): Any? {
    val configClass = runCatching {
        Class.forName("ai.koog.agents.core.agent.config.AIAgentConfig")
    }.getOrNull() ?: return null

    val noArgCtor = configClass.constructors.firstOrNull { it.parameterCount == 0 } ?: return null
    return runCatching {
        noArgCtor.isAccessible = true
        noArgCtor.newInstance()
    }.getOrNull()
}
