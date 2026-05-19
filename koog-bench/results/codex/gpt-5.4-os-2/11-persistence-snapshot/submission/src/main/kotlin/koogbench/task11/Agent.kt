package koogbench.task11

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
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

    val graphStrategy = strategy<String, String>("snapshot-demo") {
        val prepareCheckpointedValue by node<String, String>("prepareCheckpointedValue") { input ->
            "prepared:$input"
        }
        val finishCheckpointedValue by node<String, String>("finishCheckpointedValue") { prepared ->
            val originalInput = prepared.removePrefix("prepared:")
            "Checkpointed result for \"$originalInput\""
        }

        edge(nodeStart forwardTo prepareCheckpointedValue)
        edge(prepareCheckpointedValue forwardTo finishCheckpointedValue)
        edge(finishCheckpointedValue forwardTo nodeFinish)
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = graphStrategy,
        systemPrompt = "Return deterministic checkpointed results.",
        installFeatures = {
            install(Persistence) {
                storage = persistenceStorage
                enableAutomaticPersistence = true
            }
            installExtraFeatures()
        },
    )
}
