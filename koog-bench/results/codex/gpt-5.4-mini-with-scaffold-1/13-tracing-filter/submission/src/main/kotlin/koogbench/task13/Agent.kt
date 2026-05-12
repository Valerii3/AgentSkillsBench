package koogbench.task13

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.nodeLLMRequest
import ai.koog.agents.core.dsl.extension.onAssistantMessage
import ai.koog.agents.core.feature.message.FeatureMessage
import ai.koog.agents.features.tracing.feature.Tracing
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLModel
import io.mockk.mockk

fun buildAgent(
    executor: PromptExecutor,
    llmTraceSink: MutableList<FeatureMessage>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val agentStrategy = strategy<String, String>("tracing-filter-agent") {
        val llmRequest by nodeLLMRequest()

        edge(nodeStart forwardTo llmRequest)
        edge(llmRequest forwardTo nodeFinish onAssistantMessage { true })
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = mockk<LLModel>(relaxed = true),
        strategy = agentStrategy,
    ) {
        install(Tracing) {
            addMessageProcessor { message: FeatureMessage ->
                if (isLlmLifecycleMessage(message)) {
                    llmTraceSink.add(message)
                }
            }
        }
        installExtraFeatures()
    }
}

private fun isLlmLifecycleMessage(message: FeatureMessage): Boolean {
    val simpleName = message::class.simpleName.orEmpty()
    return simpleName.startsWith("LLM", ignoreCase = true) &&
        !simpleName.contains("Node", ignoreCase = true) &&
        (simpleName.contains("Start", ignoreCase = true) ||
            simpleName.contains("Complete", ignoreCase = true))
}
