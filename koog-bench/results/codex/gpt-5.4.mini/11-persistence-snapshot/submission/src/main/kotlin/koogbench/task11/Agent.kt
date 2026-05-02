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

private val snapshotStrategy = strategy<String, String>("snapshot-demo") {
    val prepareCheckpointedValue by node<String, String>("prepareCheckpointedValue") { _, input ->
        "checkpoint:$input"
    }

    val finishCheckpointedValue by node<String, String>("finishCheckpointedValue") { _, input ->
        "Final result: ${input.removePrefix("checkpoint:")}"
    }

    edge(nodeStart forwardTo prepareCheckpointedValue)
    edge(prepareCheckpointedValue forwardTo finishCheckpointedValue)
    edge(finishCheckpointedValue forwardTo nodeFinish)
}

fun buildAgent(
    executor: PromptExecutor,
    storage: PersistenceStorageProvider<*>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> = AIAgent.builder()
    .promptExecutor(executor)
    .llmModel(OpenAIModels.Chat.GPT4oMini)
    .systemPrompt("Return a deterministic string that includes the user's input.")
    .graphStrategy(snapshotStrategy)
    .install {
        install(Persistence) {
            this.storage = storage
        }
        installExtraFeatures()
    }
    .build()
