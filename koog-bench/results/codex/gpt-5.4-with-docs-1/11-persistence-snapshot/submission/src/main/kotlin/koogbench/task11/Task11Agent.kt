package koogbench.task11

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.node
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.snapshot.feature.Persistence
import ai.koog.agents.snapshot.providers.PersistenceStorageProvider
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

private fun persistenceEchoStrategy() = strategy<String, String>("task11-persistence-snapshot") {
    val checkpointableEcho by node<String, String>("checkpointable-echo") { input ->
        "Snapshot persisted for input: $input"
    }

    edge(nodeStart forwardTo checkpointableEcho)
    edge(checkpointableEcho forwardTo nodeFinish)
}

fun buildAgent(
    executor: PromptExecutor,
    storage: PersistenceStorageProvider<*>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> = AIAgent(
    promptExecutor = executor,
    llmModel = OpenAIModels.Chat.GPT4oMini,
    strategy = persistenceEchoStrategy(),
) {
    install(Persistence) {
        this.storage = storage
    }

    installExtraFeatures()
}
