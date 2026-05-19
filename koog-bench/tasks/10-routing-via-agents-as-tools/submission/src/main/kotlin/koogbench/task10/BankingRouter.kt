package koogbench.task10

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.tools
import ai.koog.agents.ext.agent.chatAgentStrategy
import ai.koog.agents.ext.tool.createAgentTool
import ai.koog.prompt.executor.model.PromptExecutor
import kotlinx.coroutines.runBlocking

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val model = executor.model

    // Create transfer money sub-agent
    val transferAgent = AIAgent(
        promptExecutor = executor,
        llmModel = model,
        systemPrompt = "You are a money transfer specialist. Help users with transferring money between accounts. " +
                "Provide clear confirmation of transfer details, including sender, receiver, and amount.",
        strategy = ai.koog.agents.core.agent.singleRunStrategy()
    )

    // Create transaction analytics sub-agent
    val analyticsAgent = AIAgent(
        promptExecutor = executor,
        llmModel = model,
        systemPrompt = "You are a transaction analysis specialist. Help users understand their transaction history, " +
                "patterns, and provide insights about their spending or income. Analyze transactions and provide summaries.",
        strategy = ai.koog.agents.core.agent.singleRunStrategy()
    )

    // Create agent-tools from sub-agents using Koog's createAgentTool API
    val transferMoneyTool = createAgentTool(
        name = "transferMoney",
        description = "Transfer money between accounts. Use this when the user wants to send or transfer money.",
        agent = transferAgent
    )

    val analyzeTransactionsTool = createAgentTool(
        name = "analyzeTransactions",
        description = "Analyze transactions and provide insights about transaction history, patterns, and spending. Use this when the user wants to understand their transactions or get analytics.",
        agent = analyticsAgent
    )

    // Create tool registry with agent-tools
    val toolRegistry = ToolRegistry {
        tool(transferMoneyTool)
        tool(analyzeTransactionsTool)
    }

    // Create top-level router agent
    val routerAgent = GraphAIAgent(
        promptExecutor = executor,
        llmModel = model,
        systemPrompt = "You are a banking router assistant. Your job is to understand the user's banking request " +
                "and delegate it to the appropriate specialist:\n" +
                "- Use the 'transferMoney' tool when the user wants to send or transfer money\n" +
                "- Use the 'analyzeTransactions' tool when the user wants to analyze transactions or understand their spending\n" +
                "After the specialist completes their task, provide a concise response to the user.",
        strategy = chatAgentStrategy(),
        toolRegistry = toolRegistry,
        temperature = 0.7,
        maxIterations = 10,
        installFeatures = installExtraFeatures
    )

    return routerAgent
}
