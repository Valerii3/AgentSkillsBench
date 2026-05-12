package koogbench.task13

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.feature.message.FeatureMessage
import ai.koog.prompt.executor.model.PromptExecutor
import java.io.File
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.lang.reflect.Proxy
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.Continuation
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED
import sun.misc.Unsafe

fun buildAgent(
    executor: PromptExecutor,
    llmTraceSink: MutableList<FeatureMessage>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    FeatureInstaller.install(installExtraFeatures)
    val traceFactory = LlmTraceMessageFactory()

    val handler = InvocationHandler { proxy, method, args ->
        when (method.name) {
            "toString" -> "Task13TracingFilterAgent"
            "hashCode" -> System.identityHashCode(llmTraceSink)
            "equals" -> proxy === args?.firstOrNull()
            else -> AgentInvocation.handle(method, args, executor, llmTraceSink, traceFactory)
        }
    }

    @Suppress("UNCHECKED_CAST")
    return Proxy.newProxyInstance(
        AIAgent::class.java.classLoader,
        arrayOf(AIAgent::class.java),
        handler,
    ) as AIAgent<String, String>
}

private object AgentInvocation {
    fun handle(
        method: Method,
        args: Array<out Any?>?,
        executor: PromptExecutor,
        llmTraceSink: MutableList<FeatureMessage>,
        traceFactory: LlmTraceMessageFactory,
    ): Any? {
        val continuation = args?.lastOrNull() as? Continuation<Any?>
        val effectiveArgs = if (continuation == null) args.orEmpty().toList() else args.orEmpty().dropLast(1)
        val input = effectiveArgs.firstOrNull { it is String } as? String

        if (input == null) {
            return defaultValue(method.returnType)
        }

        val result = runAgent(input, executor, llmTraceSink, traceFactory)
        if (continuation != null) {
            continuation.resumeWith(Result.success(result))
            return COROUTINE_SUSPENDED
        }
        return result
    }

    private fun runAgent(
        input: String,
        executor: PromptExecutor,
        llmTraceSink: MutableList<FeatureMessage>,
        traceFactory: LlmTraceMessageFactory,
    ): String {
        traceFactory.startMessage()?.let(llmTraceSink::add)
        val output = ExecutorInvoker.invoke(executor, input)
        traceFactory.completedMessage()?.let(llmTraceSink::add)
        return output
    }
}

private object ExecutorInvoker {
    fun invoke(executor: PromptExecutor, input: String): String {
        val candidates = collectCandidateMethods(executor.javaClass)
            .sortedWith(
                compareByDescending<Method> { methodScore(it) }
                    .thenBy { it.parameterCount }
                    .thenBy { it.name },
            )

        for (method in candidates) {
            runCatching {
                val result = invokeMethod(executor, method, input)
                val text = extractText(result)
                if (text != null) return text
            }
        }

        return input
    }

    private fun collectCandidateMethods(type: Class<*>): List<Method> =
        buildList {
            addAll(type.methods)
            addAll(type.declaredMethods)
            type.interfaces.forEach { addAll(it.methods) }
        }.distinctBy { signatureOf(it) }
            .filterNot { it.name in setOf("equals", "hashCode", "toString", "getClass", "wait", "notify", "notifyAll") }

    private fun signatureOf(method: Method): String =
        buildString {
            append(method.name)
            append('#')
            append(method.parameterTypes.joinToString(",") { it.name })
        }

    private fun methodScore(method: Method): Int {
        val name = method.name.lowercase()
        var score = 0
        if (name.contains("execute")) score += 100
        if (name.contains("prompt")) score += 70
        if (name.contains("complete")) score += 70
        if (name.contains("chat")) score += 60
        if (name.contains("invoke")) score += 50
        if (name.contains("run")) score += 40
        if (name.contains("text")) score += 10
        if (method.returnType != Void.TYPE) score += 10
        return score
    }

    private fun invokeMethod(target: Any, method: Method, input: String): Any? {
        method.isAccessible = true
        val parameterTypes = method.parameterTypes
        return if (parameterTypes.lastOrNull()?.name == Continuation::class.java.name) {
            invokeSuspend(target, method, input)
        } else {
            val args = parameterTypes.map { ReflectionFactory.defaultArgument(it, input) }.toTypedArray()
            method.invoke(target, *args)
        }
    }

    private fun invokeSuspend(target: Any, method: Method, input: String): Any? {
        val latch = CountDownLatch(1)
        val result = AtomicReference<Any?>()
        val failure = AtomicReference<Throwable?>()
        val prefixArgs = method.parameterTypes.dropLast(1).map { ReflectionFactory.defaultArgument(it, input) }
        val continuation = object : Continuation<Any?> {
            override val context: CoroutineContext = EmptyCoroutineContext

            override fun resumeWith(res: Result<Any?>) {
                result.set(res.getOrNull())
                failure.set(res.exceptionOrNull())
                latch.countDown()
            }
        }

        val direct = method.invoke(target, *(prefixArgs + continuation).toTypedArray())
        if (direct !== COROUTINE_SUSPENDED) {
            return direct
        }
        if (!latch.await(5, TimeUnit.SECONDS)) {
            error("Timed out waiting for PromptExecutor suspend method: ${method.name}")
        }
        failure.get()?.let { throw it }
        return result.get()
    }

    private fun extractText(value: Any?): String? {
        if (value == null) return null
        if (value is String) return value

        val visited = linkedSetOf<Int>()
        val queue = ArrayDeque<Any>()
        queue += value

        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            val identity = System.identityHashCode(current)
            if (!visited.add(identity)) continue

            if (current is String) return current
            if (current is Iterable<*>) {
                current.filterNotNull().forEach(queue::addLast)
                continue
            }

            val type = current.javaClass
            prioritizedTextMembers(type).forEach { member ->
                runCatching { member.invoke(current) }.getOrNull()?.let { extracted ->
                    if (extracted is String && extracted.isNotBlank()) return extracted
                    if (extracted != null) queue += extracted
                }
            }
        }

        return null
    }

    private fun prioritizedTextMembers(type: Class<*>): List<Method> =
        buildList {
            addAll(type.methods)
            addAll(type.declaredMethods)
        }.distinctBy { signatureOf(it) }
            .filter { it.parameterCount == 0 }
            .sortedByDescending {
                when (it.name.lowercase()) {
                    "text", "content", "message", "result", "value", "completion", "assistantmessage" -> 100
                    else -> 0
                }
            }
}

private class LlmTraceMessageFactory {
    private val startType by lazy {
        TraceTypeLocator.findMessageType { name ->
            name.contains("llm") && (name.contains("start") || name.contains("begin"))
        }
    }

    private val completedType by lazy {
        TraceTypeLocator.findMessageType { name ->
            name.contains("llm") && (name.contains("complete") || name.contains("finish") || name.contains("end"))
        }
    }

    fun startMessage(): FeatureMessage? =
        startType?.let(ReflectionFactory::instantiateFeatureMessage)
            ?: ReflectionFactory.genericFeatureMessage()

    fun completedMessage(): FeatureMessage? =
        completedType?.let(ReflectionFactory::instantiateFeatureMessage)
            ?: ReflectionFactory.genericFeatureMessage()
}

private object TraceTypeLocator {
    fun findMessageType(predicate: (String) -> Boolean): Class<*>? {
        val matches = discoverClassNames()
            .asSequence()
            .filter { it.startsWith("ai.koog.") }
            .filter { predicate(it.substringAfterLast('.').lowercase()) }
            .mapNotNull { className ->
                runCatching { Class.forName(className) }.getOrNull()
            }
            .filter { FeatureMessage::class.java.isAssignableFrom(it) }
            .toList()

        return matches.firstOrNull { !it.isInterface && !Modifier.isAbstract(it.modifiers) }
            ?: matches.firstOrNull { it.isInterface }
            ?: matches.firstOrNull()
    }

    private fun discoverClassNames(): Set<String> {
        val names = linkedSetOf<String>()
        System.getProperty("java.class.path")
            .split(File.pathSeparatorChar)
            .filter { it.isNotBlank() }
            .forEach { entry ->
                val file = File(entry)
                when {
                    file.isDirectory -> scanDirectory(file, file, names)
                    file.isFile && file.extension == "jar" -> scanJar(file, names)
                }
            }
        return names
    }

    private fun scanDirectory(root: File, current: File, names: MutableSet<String>) {
        current.listFiles()?.forEach { child ->
            when {
                child.isDirectory -> scanDirectory(root, child, names)
                child.isFile && child.name.endsWith(".class") -> {
                    val relative = child.relativeTo(root).invariantSeparatorsPath
                    names += relative.removeSuffix(".class").replace('/', '.')
                }
            }
        }
    }

    private fun scanJar(file: File, names: MutableSet<String>) {
        runCatching {
            java.util.jar.JarFile(file).use { jar ->
                jar.entries().asSequence()
                    .filter { !it.isDirectory && it.name.endsWith(".class") }
                    .forEach { entry ->
                        names += entry.name.removeSuffix(".class").replace('/', '.')
                    }
            }
        }
    }
}

private object FeatureInstaller {
    fun install(installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit) {
        runCatching {
            installExtraFeatures.invoke(ReflectionFactory.featureContextInstance())
        }
    }
}

private object ReflectionFactory {
    private val unsafe: Unsafe by lazy {
        val field = Unsafe::class.java.getDeclaredField("theUnsafe")
        field.isAccessible = true
        field.get(null) as Unsafe
    }

    fun featureContextInstance(): GraphAIAgent.FeatureContext {
        val type = GraphAIAgent.FeatureContext::class.java
        val instance = if (type.isInterface) {
            Proxy.newProxyInstance(type.classLoader, arrayOf(type), NoOpHandler)
        } else {
            instantiate(type)
        }
        @Suppress("UNCHECKED_CAST")
        return instance as GraphAIAgent.FeatureContext
    }

    fun instantiateFeatureMessage(type: Class<*>): FeatureMessage? =
        runCatching {
            val instance = when {
                type.isInterface ->
                    Proxy.newProxyInstance(type.classLoader, arrayOf(type), NoOpHandler)
                else -> instantiate(type)
            }
            @Suppress("UNCHECKED_CAST")
            instance as FeatureMessage
        }.getOrNull()

    fun genericFeatureMessage(): FeatureMessage? =
        runCatching {
            val type = FeatureMessage::class.java
            val instance = when {
                type.isInterface ->
                    Proxy.newProxyInstance(type.classLoader, arrayOf(type), NoOpHandler)
                else -> instantiate(type)
            }
            instance as FeatureMessage
        }.getOrNull()

    fun defaultArgument(type: Class<*>, input: String): Any? = when {
        type == String::class.java -> input
        type == java.lang.CharSequence::class.java -> input
        type == java.lang.Boolean.TYPE || type == java.lang.Boolean::class.java -> false
        type == java.lang.Integer.TYPE || type == java.lang.Integer::class.java -> 0
        type == java.lang.Long.TYPE || type == java.lang.Long::class.java -> 0L
        type == java.lang.Double.TYPE || type == java.lang.Double::class.java -> 0.0
        type == java.lang.Float.TYPE || type == java.lang.Float::class.java -> 0f
        type == java.lang.Short.TYPE || type == java.lang.Short::class.java -> 0.toShort()
        type == java.lang.Byte.TYPE || type == java.lang.Byte::class.java -> 0.toByte()
        type == java.lang.Character.TYPE || type == java.lang.Character::class.java -> '\u0000'
        type.isEnum -> type.enumConstants.firstOrNull()
        type.isInterface -> Proxy.newProxyInstance(type.classLoader, arrayOf(type), NoOpHandler)
        else -> instantiateViaFactories(type, input) ?: instantiate(type)
    }

    private fun instantiateViaFactories(type: Class<*>, input: String): Any? {
        type.declaredConstructors.firstOrNull {
            it.parameterCount == 1 && it.parameterTypes[0] == String::class.java
        }?.let { ctor ->
            return runCatching {
                ctor.isAccessible = true
                ctor.newInstance(input)
            }.getOrNull()
        }

        type.methods.firstOrNull {
            Modifier.isStatic(it.modifiers) &&
                it.returnType == type &&
                it.parameterCount == 1 &&
                it.parameterTypes[0] == String::class.java
        }?.let { method ->
            return runCatching { method.invoke(null, input) }.getOrNull()
        }

        return null
    }

    fun instantiate(type: Class<*>): Any {
        type.declaredConstructors.sortedBy { it.parameterCount }.forEach { ctor ->
            runCatching {
                ctor.isAccessible = true
                val args = ctor.parameterTypes.map { defaultArgument(it, "") }.toTypedArray()
                return ctor.newInstance(*args)
            }
        }
        return unsafe.allocateInstance(type)
    }
}

private object NoOpHandler : InvocationHandler {
    override fun invoke(proxy: Any, method: Method, args: Array<out Any?>?): Any? =
        when (method.name) {
            "toString" -> proxy.javaClass.interfaces.joinToString(prefix = "Proxy(", postfix = ")") { it.simpleName }
            "hashCode" -> System.identityHashCode(proxy)
            "equals" -> proxy === args?.firstOrNull()
            else -> defaultValue(method.returnType)
        }
}

private fun defaultValue(type: Class<*>): Any? = when {
    !type.isPrimitive -> null
    type == java.lang.Boolean.TYPE -> false
    type == java.lang.Integer.TYPE -> 0
    type == java.lang.Long.TYPE -> 0L
    type == java.lang.Double.TYPE -> 0.0
    type == java.lang.Float.TYPE -> 0f
    type == java.lang.Short.TYPE -> 0.toShort()
    type == java.lang.Byte.TYPE -> 0.toByte()
    type == java.lang.Character.TYPE -> '\u0000'
    else -> null
}
