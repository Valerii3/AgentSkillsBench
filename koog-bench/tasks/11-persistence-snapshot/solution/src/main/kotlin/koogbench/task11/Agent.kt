package koogbench.task11

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.dsl.builder.node
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.snapshot.feature.Persistence
import ai.koog.agents.snapshot.providers.PersistenceStorageProvider
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

fun buildAgent(
    executor: PromptExecutor,
    storage: PersistenceStorageProvider<*>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val snapshotStrategy = strategy<String, String>("snapshot-demo") {
        val prepareCheckpointedValue by node<String, String>("prepareCheckpointedValue") { input ->
            "checkpointed:$input"
        }
        val finishCheckpointedValue by node<String, String>("finishCheckpointedValue") { value ->
            "completed:$value"
        }

        nodeStart then prepareCheckpointedValue then finishCheckpointedValue then nodeFinish
    }

    val config = AIAgentConfig(
        prompt = prompt("snapshot") {
            system("You are a deterministic snapshot benchmark agent.")
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 10,
    )

    return AIAgent(
        promptExecutor = executor,
        strategy = snapshotStrategy,
        agentConfig = config,
    ) {
        install(Persistence) {
            this.storage = storage
        }
        installExtraFeatures()
    }
}
