package koogbench.task11

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.node
import ai.koog.agents.snapshot.feature.Persistence
import ai.koog.agents.snapshot.feature.RollbackStrategy
import ai.koog.agents.snapshot.providers.PersistenceStorageProvider
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLMCapability
import ai.koog.prompt.llm.LLModel
import ai.koog.prompt.llm.LLMProvider

fun buildAgent(
    executor: PromptExecutor,
    storage: PersistenceStorageProvider<*>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val model = LLModel(
        provider = LLMProvider.Ollama,
        id = "koogbench-task11-deterministic",
        capabilities = listOf(LLMCapability.Completion),
        contextLength = 8192L,
        maxOutputTokens = 128L,
    )

    val graphStrategy = strategy<String, String>("task11-persistence-snapshot") {
        val captureInput by node<String, String>(name = "captureInput") { input ->
            input
        }

        val renderResult by node<String, String>(name = "renderResult") { input ->
            "Task 11 processed input: $input"
        }

        edge(nodeStart forwardTo captureInput)
        edge(captureInput forwardTo renderResult)
        edge(renderResult forwardTo nodeFinish)
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = model,
        strategy = graphStrategy,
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
