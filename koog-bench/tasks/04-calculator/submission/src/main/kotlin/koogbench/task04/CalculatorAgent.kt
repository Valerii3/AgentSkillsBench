package koogbench.task04

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.AIAgentService
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.ToolCalls
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.agent.singleRunStrategy
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

private const val SYSTEM_PROMPT = """
You are a calculator assistant.

Rules:
- Use the provided calculator tools for every arithmetic operation. Never do arithmetic directly in plain text.
- The available tools are plus, minus, multiply, and divide. Each accepts two numbers named a and b.
- For multi-step problems, break the work into the smallest required arithmetic steps and use tools for each step.
- When the user asks multiple independent calculations, issue multiple tool calls in the same step when possible.
- After the tool results are available, answer in natural language and include the final result for each requested calculation.
- Keep the response concise, but clear.
"""

private class CalculatorTools : ToolSet {
    @Tool("plus")
    @LLMDescription("Adds two numbers and returns the numeric result as text.")
    fun plus(
        @LLMDescription("The first addend.") a: Float,
        @LLMDescription("The second addend.") b: Float,
    ): String = (a + b).toString()

    @Tool("minus")
    @LLMDescription("Subtracts b from a and returns the numeric result as text.")
    fun minus(
        @LLMDescription("The number to subtract from.") a: Float,
        @LLMDescription("The number to subtract.") b: Float,
    ): String = (a - b).toString()

    @Tool("multiply")
    @LLMDescription("Multiplies two numbers and returns the numeric result as text.")
    fun multiply(
        @LLMDescription("The first factor.") a: Float,
        @LLMDescription("The second factor.") b: Float,
    ): String = (a * b).toString()

    @Tool("divide")
    @LLMDescription("Divides a by b and returns the numeric result as text.")
    fun divide(
        @LLMDescription("The dividend.") a: Float,
        @LLMDescription("The divisor.") b: Float,
    ): String = (a / b).toString()
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tools(CalculatorTools())
    }

    val agentConfig = AIAgentConfig(
        prompt = prompt("task04-calculator") {
            system(SYSTEM_PROMPT.trimIndent())
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 20,
    )

    return AIAgentService(
        promptExecutor = executor,
        agentConfig = agentConfig,
        strategy = singleRunStrategy(ToolCalls.PARALLEL),
        toolRegistry = toolRegistry,
        installFeatures = installExtraFeatures,
    )
}
