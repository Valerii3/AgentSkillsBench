package koogbench.task11

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.*
import ai.koog.agents.snapshot.feature.Persistence
import ai.koog.agents.snapshot.providers.PersistenceStorageProvider
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

private data class SnapshotPayload(
    val originalInput: String,
    val normalizedInput: String,
)

fun buildAgent(
    executor: PromptExecutor,
    storage: PersistenceStorageProvider<*>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val snapshotStrategy = strategy<String, String>("task11-persistence-snapshot") {
        val preparePayload by node<String, SnapshotPayload> { input ->
            SnapshotPayload(
                originalInput = input,
                normalizedInput = input.trim(),
            )
        }

        val renderResult by node<SnapshotPayload, String> { payload ->
            "Snapshot complete for '${payload.originalInput}' (normalized='${payload.normalizedInput}')"
        }

        edge(nodeStart forwardTo preparePayload)
        edge(preparePayload forwardTo renderResult)
        edge(renderResult forwardTo nodeFinish)
    }

    val agentConfig = AIAgentConfig(
        prompt = prompt("task11-persistence-snapshot") {
            system("Process input deterministically and persist execution checkpoints.")
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 8,
    )

    return GraphAIAgent(
        promptExecutor = executor,
        agentConfig = agentConfig,
        strategy = snapshotStrategy,
    ) {
        install(Persistence) {
            this.storage = storage
            enableAutomaticPersistence = true
        }

        installExtraFeatures()
    }
}
