package koogbench.task10

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agentTool.createAgentTool
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    // Create the transfer money sub-agent
    val transferMoneyAgent = GraphAIAgent.Builder(
        executor = executor,
        name = "TransferAgent",
        prompt = prompt {
            system("You are a money transfer specialist agent. Help users transfer money between accounts.")
        }
    ).build()

    // Create the transaction analytics sub-agent
    val analyzeTransactionsAgent = GraphAIAgent.Builder(
        executor = executor,
        name = "AnalyticsAgent",
        prompt = prompt {
            system("You are a transaction analytics specialist agent. Help users analyze their transaction history.")
        }
    ).build()

    // Build the router agent
    val routerAgent = GraphAIAgent.Builder(
        executor = executor,
        name = "BankingRouter",
        prompt = prompt {
            system(
                """You are a banking router agent. Your job is to route user requests to the appropriate specialist agent.

                The user will ask about either:
                1. Transferring money - use the transferMoney tool
                2. Analyzing transactions - use the analyzeTransactions tool

                Route the request to the appropriate agent tool and return a natural language response based on the result."""
            )
        }
    ).apply {
        // Register the transferMoney agent as a tool
        addTool(createAgentTool(
            agent = transferMoneyAgent,
            name = "transferMoney",
            description = "Transfer money between accounts"
        ))

        // Register the analyzeTransactions agent as a tool
        addTool(createAgentTool(
            agent = analyzeTransactionsAgent,
            name = "analyzeTransactions",
            description = "Analyze transaction history"
        ))

        // Install extra features
        installExtraFeatures()
    }.build()

    return routerAgent
}
