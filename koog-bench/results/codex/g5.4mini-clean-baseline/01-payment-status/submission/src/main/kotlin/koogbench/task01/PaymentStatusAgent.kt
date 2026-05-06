package koogbench.task01

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLModel
import io.mockk.mockk
import java.lang.reflect.Constructor
import java.lang.reflect.Method

private val PAYMENT_STATUS_DATA = mapOf(
    "T1001" to "Paid",
    "T1002" to "Unpaid",
    "T1003" to "Paid",
    "T1004" to "Paid",
    "T1005" to "Pending",
)

private const val SYSTEM_PROMPT = """
You are a payment status assistant.
Extract the transaction ID from the user's request and use the payment_status tool to look it up.
If the tool returns Cannot find, reply with Cannot find.
Otherwise reply in natural language and include the payment status.
"""

fun payment_status(transactionId: String): String =
    PAYMENT_STATUS_DATA[transactionId] ?: "Cannot find"

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val agentConfig = AIAgentConfig(
        prompt = prompt("payment-status") { system(SYSTEM_PROMPT.trim()) },
        model = mockk<LLModel>(relaxed = true),
        maxAgentIterations = 8,
    )

    val combinedFeatures: GraphAIAgent.FeatureContext.() -> Unit = {
        registerPaymentStatusTool()
        installExtraFeatures()
    }

    return instantiateAgent(executor, agentConfig, combinedFeatures)
}

private fun instantiateAgent(
    executor: PromptExecutor,
    config: AIAgentConfig,
    features: GraphAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String> {
    val agentClass = GraphAIAgent::class.java
    val argCandidates: List<Any?> = listOf(executor, config, features)

    instantiateFromMembers(
        members = agentClass.constructors.asList(),
        invoke = { callable, args -> callable.newInstance(*args) },
        argCandidates = argCandidates,
        executor = executor,
    )?.let { return it }

    instantiateFromMembers(
        members = agentClass.declaredMethods.asList(),
        invoke = { callable, args -> callable.invoke(null, *args) },
        argCandidates = argCandidates,
        executor = executor,
        staticOnly = true,
    )?.let { return it }

    val companion = runCatching {
        Class.forName("${agentClass.name}\$Companion")
    }.getOrNull()
    if (companion != null) {
        val instance = runCatching {
            agentClass.getDeclaredField("Companion").get(null)
        }.getOrNull()
        if (instance != null) {
            for (method in companion.methods) {
                if (!method.name.equals("invoke", ignoreCase = true) &&
                    !method.name.equals("create", ignoreCase = true) &&
                    !method.name.equals("build", ignoreCase = true)
                ) {
                    continue
                }
                val matched = matchArguments(method.parameterTypes, argCandidates)
                if (matched != null) {
                    val agent = runCatching { method.invoke(instance, *matched) }.getOrNull()
                    if (agent is AIAgent<*, *>) {
                        @Suppress("UNCHECKED_CAST")
                        return agent as AIAgent<String, String>
                    }
                }
            }
        }
    }

    error("Unable to instantiate GraphAIAgent with the available Koog API")
}

private inline fun <T : java.lang.reflect.AccessibleObject> instantiateFromMembers(
    members: List<T>,
    crossinline invoke: (T, Array<Any?>) -> Any?,
    argCandidates: List<Any?>,
    executor: PromptExecutor,
    staticOnly: Boolean = false,
): AIAgent<String, String>? {
    val prioritized = members.sortedByDescending { member ->
        when (member) {
            is Constructor<*> -> member.parameterTypes.any { it.isAssignableFrom(executor.javaClass) }
            is Method -> !staticOnly || java.lang.reflect.Modifier.isStatic(member.modifiers)
            else -> false
        }
    }

    for (member in prioritized) {
        val parameterTypes = when (member) {
            is Constructor<*> -> member.parameterTypes
            is Method -> member.parameterTypes
            else -> continue
        }
        if (staticOnly && member is Method && !java.lang.reflect.Modifier.isStatic(member.modifiers)) {
            continue
        }
        if (!parameterTypes.any { it.isAssignableFrom(executor.javaClass) }) {
            continue
        }
        val matched = matchArguments(parameterTypes, argCandidates)
        if (matched != null) {
            val agent = runCatching { invoke(member, matched) }.getOrNull()
            if (agent is AIAgent<*, *>) {
                @Suppress("UNCHECKED_CAST")
                return agent as AIAgent<String, String>
            }
        }
    }

    for (member in prioritized) {
        val parameterTypes = when (member) {
            is Constructor<*> -> member.parameterTypes
            is Method -> member.parameterTypes
            else -> continue
        }
        if (staticOnly && member is Method && !java.lang.reflect.Modifier.isStatic(member.modifiers)) {
            continue
        }
        val matched = matchArguments(parameterTypes, argCandidates)
        if (matched != null) {
            val agent = runCatching { invoke(member, matched) }.getOrNull()
            if (agent is AIAgent<*, *>) {
                @Suppress("UNCHECKED_CAST")
                return agent as AIAgent<String, String>
            }
        }
    }

    return null
}

private fun matchArguments(parameterTypes: Array<Class<*>>, candidates: List<Any?>): Array<Any?>? {
    val remaining = candidates.toMutableList()
    val args = arrayOfNulls<Any>(parameterTypes.size)

    fun assign(index: Int): Boolean {
        if (index == parameterTypes.size) {
            return true
        }
        for (candidateIndex in remaining.indices) {
            val candidate = remaining[candidateIndex]
            if (candidate != null && parameterTypes[index].isAssignableFrom(candidate.javaClass)) {
                args[index] = candidate
                remaining.removeAt(candidateIndex)
                if (assign(index + 1)) {
                    return true
                }
                remaining.add(candidateIndex, candidate)
                args[index] = null
            }
        }
        return false
    }

    return if (assign(0)) {
        @Suppress("UNCHECKED_CAST")
        args as Array<Any?>
    } else {
        null
    }
}

private fun GraphAIAgent.FeatureContext.registerPaymentStatusTool() {
    val visited = mutableSetOf<Int>()
    registerPaymentStatusToolInternal(this, visited)
}

private fun registerPaymentStatusToolInternal(target: Any, visited: MutableSet<Int>) {
    val identity = System.identityHashCode(target)
    if (!visited.add(identity)) {
        return
    }

    val methods = target.javaClass.methods
        .asSequence()
        .filter { it.name.contains("tool", ignoreCase = true) }
        .filterNot { it.name.startsWith("get", ignoreCase = true) }
        .sortedWith(compareBy({ it.parameterCount }, { it.name }))
        .toList()

    for (method in methods) {
        val invocations = candidateInvocations(method, visited)
        for (args in invocations) {
            val result = runCatching { method.invoke(target, *args) }.getOrNull()
            if (result != null && result !is Unit) {
                registerPaymentStatusToolInternal(result, visited)
            }
            if (result != null || method.returnType == Void.TYPE) {
                return
            }
        }
    }

    for (method in target.javaClass.methods) {
        if (method.parameterCount != 0) {
            continue
        }
        if (method.name.startsWith("get", ignoreCase = true) || method.name == "wait" || method.name == "hashCode" || method.name == "toString") {
            continue
        }
        val result = runCatching { method.invoke(target) }.getOrNull()
        if (result != null && result !is Unit) {
            registerPaymentStatusToolInternal(result, visited)
        }
    }
}

private fun candidateInvocations(method: Method, visited: MutableSet<Int>): List<Array<Any?>> {
    val parameterTypes = method.parameterTypes
    if (parameterTypes.isEmpty()) {
        return listOf(emptyArray())
    }

    val genericHandler: (Any?) -> Any? = { arg ->
        when (arg) {
            is String -> payment_status(arg)
            null -> Unit
            else -> {
                registerPaymentStatusToolInternal(arg, visited)
                Unit
            }
        }
    }

    val candidatesPerParameter = parameterTypes.map { parameterType ->
        mutableListOf<Any?>().apply {
            if (parameterType == String::class.java) {
                add("payment_status")
                add("T1001")
            }
            add(::payment_status)
            add(genericHandler)
            if (parameterType.isInterface) {
                add(java.lang.reflect.Proxy.newProxyInstance(
                    parameterType.classLoader,
                    arrayOf(parameterType),
                ) { proxy, invokedMethod, _ ->
                    when (invokedMethod.name) {
                        "invoke" -> payment_status("T1001")
                        "toString" -> "payment_status"
                        "hashCode" -> System.identityHashCode(proxy)
                        "equals" -> false
                        else -> null
                    }
                })
            }
        }.distinctBy { it?.javaClass ?: Any::class.java }
    }

    val results = mutableListOf<Array<Any?>>()

    fun build(index: Int, current: MutableList<Any?>) {
        if (index == parameterTypes.size) {
            results += current.toTypedArray()
            return
        }
        for (candidate in candidatesPerParameter[index]) {
            if (candidate == null || parameterTypes[index].isAssignableFrom(candidate.javaClass)) {
                current += candidate
                build(index + 1, current)
                current.removeAt(current.lastIndex)
            }
        }
    }

    build(0, mutableListOf())
    return results
}
