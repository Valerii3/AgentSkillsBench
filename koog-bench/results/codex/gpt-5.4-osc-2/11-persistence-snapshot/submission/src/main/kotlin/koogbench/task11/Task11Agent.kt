package koogbench.task11

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.dsl.builder.forwardTo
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
    val config = AIAgentConfig(
        prompt = prompt("task11-persistence-snapshot") {
            system("Return deterministic checkpointable responses.")
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 8,
    )

    val graph = strategy<String, String>("persistence-snapshot") {
        val prepare by node<String, String>("prepare") { input ->
            "checkpoint-ready input: $input"
        }
        val complete by node<String, String>("complete") { prepared ->
            "Persistent snapshot response for $prepared"
        }

        edge(nodeStart forwardTo prepare)
        edge(prepare forwardTo complete)
        edge(complete forwardTo nodeFinish)
    }

    return GraphAIAgent(
        promptExecutor = executor,
        agentConfig = config,
        strategy = graph,
        installFeatures = {
            install(Persistence) {
                this.storage = storage
                enableAutomaticPersistence = true
            }
            installExtraFeatures()
        },
    )
}
