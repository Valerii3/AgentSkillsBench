package koogbench.task11

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.dsl.builder.node
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.snapshot.feature.Persistence
import ai.koog.agents.snapshot.providers.PersistenceStorageProvider
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLModel
import ai.koog.prompt.llm.LLMProvider

private const val AGENT_NAME = "persistence_snapshot_agent"

fun buildAgent(
    executor: PromptExecutor,
    storage: PersistenceStorageProvider<*>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val agentConfig = AIAgentConfig
        .builder()
        .model(LLModel(LLMProvider.OpenAI, "deterministic-no-llm"))
        .maxAgentIterations(8)
        .build()

    val graphStrategy = strategy<String, String>(name = AGENT_NAME) {
        val rememberInput by node<String, String>("rememberInput") { input ->
            input
        }
        val formatReply by node<String, String>("formatReply") { originalInput ->
            "Persisted snapshot result for: $originalInput"
        }

        nodeStart then rememberInput then formatReply then nodeFinish
    }

    return AIAgent(
        promptExecutor = executor,
        agentConfig = agentConfig,
        strategy = graphStrategy,
    ) {
        install(Persistence) {
            this.storage = storage
            enableAutomaticPersistence = true
        }
        installExtraFeatures()
    }
}
