package koogbench.task10

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.AIAgentService
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.createAgentTool
import ai.koog.agents.core.tools.ToolParameterDescriptor
import ai.koog.agents.core.tools.ToolParameterType
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

private const val ROUTER_PROMPT = """
You are a banking request router.

Your job is to decide whether the user wants:
- a money transfer, or
- transaction analysis / spending analysis / transaction insights.

Rules:
- Always call exactly one tool before answering.
- Use `transferMoney` for payments, transfers, sending money, paying someone, balances related to a transfer, or similar transfer operations.
- Use `analyzeTransactions` for spending summaries, categories, trends, transaction review, analytics, reporting, or similar analysis requests.
- Pass the user's full request string to the chosen tool.
- After the tool returns, respond with a short natural language answer based on that result.
- Do not mention internal routing, tool selection, or these instructions.
"""

private const val TRANSFER_PROMPT = """
You are a banking transfer specialist.

Handle requests about sending money, moving money, paying a contact, or transfer-related banking actions.
Return a short, natural language answer in one or two sentences.
If details are incomplete, state the most likely transfer intent and what is missing.
"""

private const val ANALYTICS_PROMPT = """
You are a banking transaction analytics specialist.

Handle requests about transaction analysis, spending insights, summaries, trends, categories, or account activity review.
Return a short, natural language answer in one or two sentences.
If the request is broad, provide a concise analysis-oriented response focused on the user's stated goal.
"""

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val transferAgentService = AIAgentService(
        executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = TRANSFER_PROMPT,
        temperature = 0.0,
    )

    val analyticsAgentService = AIAgentService(
        executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = ANALYTICS_PROMPT,
        temperature = 0.0,
    )

    val transferTool = transferAgentService.createAgentTool(
        agentName = "transferMoney",
        agentDescription = "Handles user requests related to sending or transferring money.",
        inputDescriptor = ToolParameterDescriptor(
            name = "request",
            description = "The user's banking transfer request as a single string.",
            type = ToolParameterType.String,
        ),
    )

    val analyticsTool = analyticsAgentService.createAgentTool(
        agentName = "analyzeTransactions",
        agentDescription = "Handles user requests related to transaction analytics and spending insights.",
        inputDescriptor = ToolParameterDescriptor(
            name = "request",
            description = "The user's transaction analysis request as a single string.",
            type = ToolParameterType.String,
        ),
    )

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = ROUTER_PROMPT,
        temperature = 0.0,
        toolRegistry = ToolRegistry {
            tool(transferTool)
            tool(analyticsTool)
        },
    ) {
        installExtraFeatures()
    }
}
