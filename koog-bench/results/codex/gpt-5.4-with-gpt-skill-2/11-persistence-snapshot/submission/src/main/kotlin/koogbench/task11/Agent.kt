package koogbench.task11

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.dsl.builder.node
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.snapshot.feature.Persistence
import ai.koog.agents.snapshot.providers.PersistenceStorageProvider
import ai.koog.prompt.executor.model.PromptExecutor

fun buildAgent(
    executor: PromptExecutor,
    storage: PersistenceStorageProvider<*>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val checkpointStrategy = strategy<String, String>("snapshot-demo") {
        val prepareCheckpointedValue by node<String, String>("prepareCheckpointedValue") { input ->
            "prepared checkpoint value for: $input"
        }
        val finishCheckpointedValue by node<String, String>("finishCheckpointedValue") { prepared ->
            "Final checkpointed answer containing original input: $prepared"
        }

        nodeStart then prepareCheckpointedValue then finishCheckpointedValue then nodeFinish
    }

    return AIAgent(
        promptExecutor = executor,
        agentConfig = AIAgentConfig.withSystemPrompt(
            prompt = "Deterministic persistence snapshot agent.",
            maxAgentIterations = 4,
        ),
        strategy = checkpointStrategy,
    ) {
        install(Persistence) {
            this.storage = storage
        }
        installExtraFeatures()
    }
}
