package koogbench.task11

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.*
import ai.koog.agents.snapshot.feature.Persistence
import ai.koog.agents.snapshot.providers.PersistenceStorageProvider
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

fun buildAgent(
    executor: PromptExecutor,
    storage: PersistenceStorageProvider<*>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val persistenceStrategy = strategy<String, String>("task11-persistence-snapshot") {
        val formatResult by nodeDoNothing<String>("format-result").transform<String> { input ->
            "Persistent snapshot result: $input"
        }

        edge(nodeStart forwardTo formatResult)
        edge(formatResult forwardTo nodeFinish)
    }

    return AIAgent(
        promptExecutor = executor,
        strategy = persistenceStrategy,
        agentConfig = AIAgentConfig(
            prompt = prompt("task11-persistence-prompt") {
                system("Produce deterministic persisted responses for benchmarking.")
            },
            model = OpenAIModels.Chat.GPT4oMini,
            maxAgentIterations = 8,
        ),
    ) {
        install(Persistence) {
            this.storage = storage
            enableAutomaticPersistence = true
        }

        installExtraFeatures()
    }
}
