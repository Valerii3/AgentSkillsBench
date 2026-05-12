package koogbench.task04

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.nodeLLMRequest
import ai.koog.agents.core.dsl.extension.nodeExecuteTool
import ai.koog.agents.core.dsl.extension.nodeLLMSendToolResult
import ai.koog.agents.core.dsl.extension.onAssistantMessage
import ai.koog.agents.core.dsl.extension.onToolCall
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.asTools
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

private const val SYSTEM_PROMPT = """
You are a calculator assistant.
Use the provided arithmetic tools for every numeric computation.
Never do arithmetic in plain text without calling tools first.
If the user asks for multiple independent calculations, call the needed tools together.
If a calculation depends on an earlier result, chain additional tool calls after you receive the tool output.
Return a concise natural-language answer that includes the computed results.
"""

@LLMDescription("Calculator tools for arithmetic operations on decimal numbers.")
class CalculatorToolSet : ToolSet {
    @Tool
    @LLMDescription("Adds two numbers and returns the sum as text.")
    fun plus(a: Float, b: Float): String = (a + b).toString()

    @Tool
    @LLMDescription("Subtracts b from a and returns the difference as text.")
    fun minus(a: Float, b: Float): String = (a - b).toString()

    @Tool
    @LLMDescription("Multiplies two numbers and returns the product as text.")
    fun multiply(a: Float, b: Float): String = (a * b).toString()

    @Tool
    @LLMDescription("Divides a by b and returns the quotient as text.")
    fun divide(a: Float, b: Float): String = (a / b).toString()
}

private fun createCalculatorToolRegistry(): ToolRegistry = ToolRegistry {
    tools(CalculatorToolSet().asTools())
}

private val calculatorStrategy = strategy<String, String>("task04 calculator strategy") {
    val nodeSendInput by nodeLLMRequest()
    val nodeExecuteTool by nodeExecuteTool()
    val nodeSendToolResult by nodeLLMSendToolResult()

    edge(nodeStart forwardTo nodeSendInput)
    edge(nodeSendInput forwardTo nodeFinish onAssistantMessage { true })
    edge(nodeSendInput forwardTo nodeExecuteTool onToolCall { true })
    edge(nodeExecuteTool forwardTo nodeSendToolResult)
    edge(nodeSendToolResult forwardTo nodeFinish onAssistantMessage { true })
    edge(nodeSendToolResult forwardTo nodeExecuteTool onToolCall { true })
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = calculatorStrategy,
        toolRegistry = createCalculatorToolRegistry(),
        systemPrompt = SYSTEM_PROMPT.trimIndent(),
        temperature = 0.0,
        maxIterations = 20,
    ) {
        installExtraFeatures()
    }
}
