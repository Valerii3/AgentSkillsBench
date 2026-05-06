package koogbench.task11

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.node
import ai.koog.agents.snapshot.feature.Persistence
import ai.koog.agents.snapshot.feature.RollbackStrategy
import ai.koog.agents.snapshot.providers.PersistenceStorageProvider
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

fun buildAgent(
    executor: PromptExecutor,
    storage: PersistenceStorageProvider<*>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val graphStrategy = strategy<String, String>("task11-persistence-snapshot") {
        val transformInput by node<String, String> { input ->
            "Snapshot checkpoint result for: $input"
        }

        edge(nodeStart forwardTo transformInput)
        edge(transformInput forwardTo nodeFinish)
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = graphStrategy,
        systemPrompt = "You are a deterministic checkpointable agent.",
        installFeatures = {
            install(Persistence) {
                this.storage = storage
                enableAutomaticPersistence = true
                rollbackStrategy = RollbackStrategy.Default
            }
            installExtraFeatures()
        },
    )
}
