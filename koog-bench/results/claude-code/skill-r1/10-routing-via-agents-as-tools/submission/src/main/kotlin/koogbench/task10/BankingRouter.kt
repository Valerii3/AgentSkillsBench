package koogbench.task10

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.config.tool.createAgentTool
import ai.koog.agents.core.graph.AgentGraph
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    // Create specialized sub-agents
    val transferAgent = buildTransferAgent(executor)
    val analyticsAgent = buildAnalyticsAgent(executor)

    // Create router agent with sub-agents as tools
    val routerGraph = AgentGraph.create<String, String> {
        tool("transferMoney") {
            description = "Handle money transfers and payments"
            createAgentTool(transferAgent)
        }
        tool("analyzeTransactions") {
            description = "Analyze transactions and spending"
            createAgentTool(analyticsAgent)
        }
    }

    val routerPrompt = prompt("banking-router") {
        system("""You are a banking assistant router.
Route user requests to the appropriate specialized agent:
- transferMoney: for sending money, payments, transfers
- analyzeTransactions: for transaction analysis, history, spending patterns
Return a natural language response.""".trimMargin())
    }

    val routerAgent = GraphAIAgent(
        graph = routerGraph,
        prompt = routerPrompt,
        executor = executor
    )

    routerAgent.installExtraFeatures()

    return routerAgent
}

private fun buildTransferAgent(executor: PromptExecutor): AIAgent<String, String> {
    val graph = AgentGraph.create<String, String> {}

    val prompt = prompt("transfer-agent") {
        system("You are a money transfer specialist. Handle transfer requests and provide confirmation.")
    }

    return GraphAIAgent(
        graph = graph,
        prompt = prompt,
        executor = executor
    )
}

private fun buildAnalyticsAgent(executor: PromptExecutor): AIAgent<String, String> {
    val graph = AgentGraph.create<String, String> {}

    val prompt = prompt("analytics-agent") {
        system("You are a transaction analytics specialist. Analyze transactions and provide insights.")
    }

    return GraphAIAgent(
        graph = graph,
        prompt = prompt,
        executor = executor
    )
}
