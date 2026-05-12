package koogbench.task10

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.agent.service.AIAgentService
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLModel
import io.mockk.mockk

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val transferAgentService = AIAgentService(
        executor = executor,
        config = AIAgentConfig(
            prompt = prompt("transfer-agent") {
                system("You are a banking assistant specialized in money transfers.")
            },
            model = mockk<LLModel>(relaxed = true),
            maxAgentIterations = 5,
        ),
        toolRegistry = ToolRegistry {
            tool(
                name = "prepareTransfer",
                description = "Prepare and validate transfer details.",
            ) { "Transfer prepared" }
        },
    )

    val analysisAgentService = AIAgentService(
        executor = executor,
        config = AIAgentConfig(
            prompt = prompt("analysis-agent") {
                system("You are a banking assistant specialized in transaction analytics.")
            },
            model = mockk<LLModel>(relaxed = true),
            maxAgentIterations = 5,
        ),
        toolRegistry = ToolRegistry {
            tool(
                name = "calculateSpendingByCategory",
                description = "Analyze transactions and summarize spending patterns.",
            ) { "Analysis complete" }
        },
    )

    val classifierAgent = AIAgent(
        executor = executor,
        config = AIAgentConfig(
            prompt = prompt("classifier-agent") {
                system(
                    """
                    Classify the user's banking request.
                    Use transferMoney for sending money or making transfers.
                    Use analyzeTransactions for spending and transaction analytics questions.
                    """.trimIndent(),
                )
            },
            model = mockk<LLModel>(relaxed = true),
            maxAgentIterations = 5,
        ),
        toolRegistry = ToolRegistry {
            tool(transferAgentService.createAgentTool(
                agentName = "transferMoney",
                agentDescription = "Delegate money transfer requests to the transfer specialist agent.",
                inputDescription = "A transfer request with recipient, amount, and currency.",
            ))
            tool(analysisAgentService.createAgentTool(
                agentName = "analyzeTransactions",
                agentDescription = "Delegate transaction analytics requests to the analytics specialist agent.",
                inputDescription = "A question about spending, transactions, or categories.",
            ))
        },
    )

    installExtraFeatures.invoke(GraphAIAgent.FeatureContext())
    return classifierAgent
}
