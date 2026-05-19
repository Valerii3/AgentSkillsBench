package koogbench.task00

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.llm.model.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    return AIAgent(
        executor,
        OpenAIModels.Chat.GPT4oMini,
        "You are a helpful assistant."
    ) {
        installExtraFeatures()
    }
}
