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

fun buildAgent(
    executor: PromptExecutor,
    storage: PersistenceStorageProvider<*>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val persistenceStorage = storage

    val agentStrategy = strategy<String, String>("persistence snapshot strategy") {
        val nodeWrapInput by node<String, String> {
            "checkpointed input: $input"
        }

        edge(nodeStart forwardTo nodeWrapInput)
        edge(nodeWrapInput forwardTo nodeFinish)
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = agentStrategy,
    ) {
        @Suppress("UNCHECKED_CAST")
        install(Persistence) {
            storage = persistenceStorage as PersistenceStorageProvider<Any?>
            enableAutomaticPersistence = false
        }
        installExtraFeatures()
    }
}
