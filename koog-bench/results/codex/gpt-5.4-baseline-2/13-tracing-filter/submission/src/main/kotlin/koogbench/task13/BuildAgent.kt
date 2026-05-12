package koogbench.task13

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.feature.message.FeatureMessage
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLModel
import io.mockk.mockk
import kotlin.jvm.functions.Function1

fun buildAgent(
    executor: PromptExecutor,
    llmTraceSink: MutableList<FeatureMessage>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val agentConfig = AIAgentConfig(
        prompt = prompt("task13-tracing-filter") {
            system("You are a helpful assistant.")
        },
        model = mockk<LLModel>(relaxed = true),
        maxAgentIterations = 20,
    )

    val featureInstaller: GraphAIAgent.FeatureContext.() -> Unit = {
        installTracingReflectively(this, llmTraceSink)
        installExtraFeatures()
    }

    val agentConstructor = GraphAIAgent::class.java.constructors.firstOrNull { constructor ->
        val parameterTypes = constructor.parameterTypes
        parameterTypes.size in 2..3 &&
            parameterTypes.any { it.isAssignableFrom(executor.javaClass) || it.isAssignableFrom(PromptExecutor::class.java) } &&
            parameterTypes.any { it.isAssignableFrom(agentConfig.javaClass) || it.isAssignableFrom(AIAgentConfig::class.java) } &&
            (parameterTypes.size == 2 || parameterTypes.any { it.name == Function1::class.java.name })
    } ?: error("Unable to locate a GraphAIAgent constructor compatible with the provided executor and config")

    val args = arrayOfNulls<Any>(agentConstructor.parameterCount)
    agentConstructor.parameterTypes.forEachIndexed { index, parameterType ->
        args[index] = when {
            parameterType.isAssignableFrom(executor.javaClass) || parameterType.isAssignableFrom(PromptExecutor::class.java) -> executor
            parameterType.isAssignableFrom(agentConfig.javaClass) || parameterType.isAssignableFrom(AIAgentConfig::class.java) -> agentConfig
            parameterType.name == Function1::class.java.name || Function1::class.java.isAssignableFrom(parameterType) -> featureInstaller
            else -> error("Unsupported GraphAIAgent constructor parameter type: ${parameterType.name}")
        }
    }

    @Suppress("UNCHECKED_CAST")
    return agentConstructor.newInstance(*args) as AIAgent<String, String>
}

private fun FeatureMessage.isLlmLifecycleMessage(): Boolean {
    val fingerprint = buildString {
        append(this@isLlmLifecycleMessage::class.simpleName.orEmpty())
        append(' ')
        append(this@isLlmLifecycleMessage.toString())
    }.lowercase()

    return "llm" in fingerprint &&
        ("start" in fingerprint || "started" in fingerprint || "complete" in fingerprint || "completed" in fingerprint || "finish" in fingerprint || "finished" in fingerprint)
}

private fun installTracingReflectively(featureContext: Any, sink: MutableList<FeatureMessage>) {
    val handler: (Any?) -> Unit = handler@{ value ->
        val message = value as? FeatureMessage ?: return@handler
        if (message.isLlmLifecycleMessage()) {
            sink.add(message)
        }
    }

    val methods = featureContext.javaClass.methods
    val tracingCall = methods.firstOrNull { method ->
        method.name.contains("trac", ignoreCase = true) &&
            method.parameterCount <= 1
    }

    if (tracingCall != null) {
        try {
            tracingCall.isAccessible = true
            when (tracingCall.parameterCount) {
                0 -> {
                    val tracingTarget = tracingCall.invoke(featureContext)
                    if (tracingTarget != null && installTracingOnTarget(tracingTarget, handler)) {
                        return
                    }
                }
                1 -> {
                    tracingCall.invoke(featureContext, handler)
                    return
                }
            }
        } catch (_: Throwable) {
            // Fall back to other reflective shapes below.
        }
    }

    methods.firstOrNull { method ->
        method.name.equals("feature", ignoreCase = true) ||
            method.name.equals("install", ignoreCase = true) ||
            method.name.contains("feature", ignoreCase = true)
    }?.let { method ->
        try {
            method.isAccessible = true
            if (method.parameterCount == 1) {
                method.invoke(featureContext, handler)
                return
            }
        } catch (_: Throwable) {
            // Best effort only.
        }
    }
}

private fun installTracingOnTarget(target: Any, handler: (Any?) -> Unit): Boolean {
    val methods = target.javaClass.methods
    val messageMethod = methods.firstOrNull { method ->
        method.parameterCount == 1 &&
            (method.name.contains("message", ignoreCase = true) ||
                method.name.contains("trace", ignoreCase = true) ||
                method.name.contains("sink", ignoreCase = true) ||
                method.name.contains("filter", ignoreCase = true))
    } ?: return false

    return try {
        messageMethod.isAccessible = true
        messageMethod.invoke(target, handler)
        true
    } catch (_: Throwable) {
        false
    }
}
