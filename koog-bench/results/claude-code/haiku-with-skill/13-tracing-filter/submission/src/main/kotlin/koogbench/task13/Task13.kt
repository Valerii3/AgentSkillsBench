package koogbench.task13

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.feature.message.FeatureMessage
import ai.koog.agents.core.feature.tracing.Tracing
import ai.koog.agents.core.feature.tracing.TracingEvent
import ai.koog.prompt.executor.model.PromptExecutor

fun buildAgent(
    executor: PromptExecutor,
    llmTraceSink: MutableList<FeatureMessage>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val agent = GraphAIAgent.create<String, String> {
        input { input -> input }
        output { it }

        installExtraFeatures(this)

        installFeature(Tracing()) { feature ->
            feature.onTrace { message ->
                when (message.event) {
                    is TracingEvent.LLMCallStarted,
                    is TracingEvent.LLMCallCompleted -> llmTraceSink.add(message)
                    else -> {}
                }
            }
        }

        node("executor") {
            val result = executor.execute(input)
            output(result)
        }
    }

    return agent
}
