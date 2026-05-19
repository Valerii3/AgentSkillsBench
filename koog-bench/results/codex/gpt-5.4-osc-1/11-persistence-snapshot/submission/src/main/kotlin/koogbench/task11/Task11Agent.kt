package koogbench.task11

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.node
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.snapshot.feature.Persistence
import ai.koog.agents.snapshot.providers.PersistenceStorageProvider
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

fun buildAgent(
    executor: PromptExecutor,
    storage: PersistenceStorageProvider<*>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val graphStrategy = strategy<String, String>("task11-persistence-snapshot") {
        val captureInput by node<String, String>("captureInput") { input ->
            input
        }
        val formatResponse by node<String, String>("formatResponse") { originalInput ->
            "Persistence snapshot completed for input: $originalInput"
        }

        edge(nodeStart forwardTo captureInput)
        edge(captureInput forwardTo formatResponse)
        edge(formatResponse forwardTo nodeFinish)
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = graphStrategy,
        toolRegistry = ToolRegistry.EMPTY,
        systemPrompt = "Return deterministic responses and rely on graph persistence.",
        maxIterations = 8,
    ) {
        install(Persistence) {
            this.storage = storage
            enableAutomaticPersistence = true
        }
        installExtraFeatures()
    }
}
