package koogbench.task11

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.AIAgentService
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.snapshot.feature.Persistence
import ai.koog.agents.snapshot.providers.PersistenceStorageProvider
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import kotlinx.coroutines.runBlocking

fun buildAgent(
    executor: PromptExecutor,
    storage: PersistenceStorageProvider<*>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val persistenceStorage = storage
    val agentConfig = AIAgentConfig(
        prompt = prompt("snapshot-demo") {
            system("You are a deterministic graph agent that preserves checkpoints.")
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 8,
    )

    val agentStrategy = strategy<String, String>("snapshot-demo") {
        val prepareCheckpointedValue by node<String, String>("prepareCheckpointedValue") { input ->
            "prepared:$input"
        }

        val finishCheckpointedValue by node<String, String>("finishCheckpointedValue") { input ->
            val originalInput = input.removePrefix("prepared:")
            "snapshot result for $originalInput"
        }

        edge(nodeStart forwardTo prepareCheckpointedValue)
        edge(prepareCheckpointedValue forwardTo finishCheckpointedValue)
        edge(finishCheckpointedValue forwardTo nodeFinish)
    }

    val agentService = AIAgentService(
        promptExecutor = executor,
        agentConfig = agentConfig,
        strategy = agentStrategy,
        installFeatures = {
            install(Persistence) {
                storage = persistenceStorage
                enableAutomaticPersistence = true
            }
            installExtraFeatures()
        },
    )

    return runBlocking {
        agentService.createAgent()
    }
}
