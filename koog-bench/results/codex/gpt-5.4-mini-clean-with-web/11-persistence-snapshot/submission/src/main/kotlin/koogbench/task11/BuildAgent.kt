package koogbench.task11

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.entity.TypedGraphStrategyBuilder
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.snapshot.feature.Persistence
import ai.koog.agents.snapshot.providers.PersistenceStorageProvider
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

fun buildAgent(
    executor: PromptExecutor,
    storage: PersistenceStorageProvider<*>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val graphBuilder = TypedGraphStrategyBuilder(
        strategyName = "task11-persistence-snapshot",
        inputClass = String::class,
        outputClass = String::class,
    )

    val strategy = graphBuilder.builder.apply {
        val echo by node<String, String>("echo-input") { input ->
            "snapshot:${input}"
        }

        edge(nodeStart forwardTo echo)
        edge(echo forwardTo nodeFinish)
    }.build()

    return ai.koog.agents.core.agent.AIAgent(
        executor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = strategy,
    ) {
        install(Persistence) {
            @Suppress("UNCHECKED_CAST")
            this.storage = storage as PersistenceStorageProvider<Any>
            enableAutomaticPersistence = true
        }

        installExtraFeatures()
    }
}
