package koogbench.task11

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.snapshot.feature.Persistence
import ai.koog.agents.snapshot.providers.PersistenceStorageProvider
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLMCapability
import ai.koog.prompt.llm.LLMProvider
import ai.koog.prompt.llm.LLModel

private data class SnapshotState(
    val originalInput: String,
    val canonicalInput: String,
    val stageLabel: String,
)

private val PlaceholderModel = LLModel(
    provider = LLMProvider.OpenAI,
    id = "task11-deterministic-placeholder",
    capabilities = listOf(LLMCapability.Completion),
    contextLength = 4_096,
    maxOutputTokens = 256,
)

fun buildAgent(
    executor: PromptExecutor,
    storage: PersistenceStorageProvider<*>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val selectedModel = executor.models().firstOrNull() ?: PlaceholderModel

    val deterministicStrategy = strategy<String, String>("task11-persistence-snapshot") {
        val captureInput by node<String, SnapshotState>("capture_input") { input ->
            SnapshotState(
                originalInput = input,
                canonicalInput = input.trim().ifEmpty { input },
                stageLabel = "captured",
            )
        }

        val enrichState by node<SnapshotState, SnapshotState>("enrich_state") { state ->
            state.copy(stageLabel = "checkpointed")
        }

        val renderOutput by node<SnapshotState, String>("render_output") { state ->
            "Persistence snapshot completed for '${state.originalInput}' (canonical='${state.canonicalInput}', stage='${state.stageLabel}')"
        }

        edge(nodeStart forwardTo captureInput)
        edge(captureInput forwardTo enrichState)
        edge(enrichState forwardTo renderOutput)
        edge(renderOutput forwardTo nodeFinish)
    }

    val agentConfig = AIAgentConfig(
        prompt = prompt("task11-persistence-snapshot") {},
        model = selectedModel,
        maxAgentIterations = 8,
    )

    return AIAgent(
        promptExecutor = executor,
        strategy = deterministicStrategy,
        agentConfig = agentConfig,
    ) {
        install(Persistence) {
            this.storage = storage
            enableAutomaticPersistence = true
        }

        @Suppress("UNCHECKED_CAST")
        (this as? GraphAIAgent.FeatureContext)?.installExtraFeatures()
    }
}
