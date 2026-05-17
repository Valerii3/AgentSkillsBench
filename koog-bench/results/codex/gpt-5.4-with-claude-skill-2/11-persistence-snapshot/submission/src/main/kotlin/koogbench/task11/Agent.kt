package koogbench.task11

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.dsl.builder.node
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.snapshot.feature.Persistence
import ai.koog.agents.snapshot.providers.PersistenceStorageProvider
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

fun buildAgent(
    executor: PromptExecutor,
    storage: PersistenceStorageProvider<*>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val snapshotStrategy = strategy<String, String>("snapshot-demo") {
        val prepareCheckpointedValue by node<String, String>("prepareCheckpointedValue") { input ->
            "prepared($input)"
        }
        val finishCheckpointedValue by node<String, String>("finishCheckpointedValue") { prepared ->
            "Snapshot complete for input: ${prepared.removePrefix("prepared(").removeSuffix(")")}"
        }

        nodeStart then prepareCheckpointedValue then finishCheckpointedValue then nodeFinish
    }

    val agentConfig = AIAgentConfig.withSystemPrompt(
        prompt = "Deterministically transform the input without calling the model.",
        llm = OpenAIModels.Chat.GPT4oMini,
        id = "task11-persistence-snapshot",
        maxAgentIterations = 8,
    )

    return AIAgent(
        promptExecutor = executor,
        agentConfig = agentConfig,
        strategy = snapshotStrategy,
    ) {
        install(Persistence) {
            this.storage = storage
        }
        installExtraFeatures()
    }
}
