package koogbench.task11

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.snapshot.features.Persistence
import ai.koog.agents.snapshot.providers.PersistenceStorageProvider
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLModel
import ai.koog.prompt.llm.LLMProvider
import ai.koog.prompt.llm.LLMCapability

fun buildAgent(
    executor: PromptExecutor,
    storage: PersistenceStorageProvider<*>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val agentStrategy = strategy<String, String>("checkpoint-strategy") {
        val nodeProcess by ai.koog.agents.core.dsl.extension.node<String, String> { input ->
            "Processed: $input"
        }

        edge(nodeStart forwardTo nodeProcess)
        edge(nodeProcess forwardTo nodeFinish)
    }

    // Dummy model - required by AIAgent but won't be used since strategy is deterministic
    val dummyModel = LLModel(
        provider = LLMProvider.OpenAI,
        id = "dummy-model",
        capabilities = listOf(LLMCapability.Completion),
        contextLength = 4096L
    )

    return AIAgent(
        promptExecutor = executor,
        llmModel = dummyModel,
        strategy = agentStrategy,
        toolRegistry = ToolRegistry.EMPTY,
        systemPrompt = "Checkpoint agent",
        installFeatures = {
            install(Persistence) {
                this.storage = storage
                enableAutomaticPersistence = true
            }
            installExtraFeatures()
        }
    )
}
