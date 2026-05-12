package koogbench.task14

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.builder
import ai.koog.agents.features.mcp.feature.mcp
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

suspend fun buildAgent(
    executor: PromptExecutor,
    stdioMcpProcess: Process,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String> =
    builder<String, String> {
        promptExecutor = executor
        model = OpenAIModels.Chat.GPT4oMini
        installExtraFeatures()
        mcp {
            stdio(stdioMcpProcess.inputStream, stdioMcpProcess.outputStream)
        }
    }
