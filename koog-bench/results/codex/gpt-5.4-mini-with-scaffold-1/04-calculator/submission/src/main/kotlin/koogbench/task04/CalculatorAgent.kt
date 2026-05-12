package koogbench.task04

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.nodeExecuteTool
import ai.koog.agents.core.dsl.extension.nodeLLMRequest
import ai.koog.agents.core.dsl.extension.nodeLLMSendToolResult
import ai.koog.agents.core.dsl.extension.onAssistantMessage
import ai.koog.agents.core.dsl.extension.onToolCall
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.asTools
import ai.koog.prompt.executor.model.PromptExecutor

@LLMDescription("Calculator tools for basic arithmetic")
private class CalculatorTools : ToolSet {
    @Tool
    @LLMDescription("Adds a and b.")
    fun plus(a: Float, b: Float): String = (a + b).toString()

    @Tool
    @LLMDescription("Subtracts b from a.")
    fun minus(a: Float, b: Float): String = (a - b).toString()

    @Tool
    @LLMDescription("Multiplies a by b.")
    fun multiply(a: Float, b: Float): String = (a * b).toString()

    @Tool
    @LLMDescription("Divides a by b.")
    fun divide(a: Float, b: Float): String = (a / b).toString()
}

private fun calculatorToolRegistry(): ToolRegistry = ToolRegistry {
    tools(CalculatorTools().asTools())
}

private fun calculatorStrategy() = strategy<String, String>("calculator-agent") {
    val requestModel by nodeLLMRequest()
    val executeTool by nodeExecuteTool()
    val sendToolResult by nodeLLMSendToolResult()

    edge(nodeStart forwardTo requestModel)
    edge(requestModel forwardTo nodeFinish onAssistantMessage { true })
    edge(requestModel forwardTo executeTool onToolCall { true })
    edge(executeTool forwardTo sendToolResult)
    edge(sendToolResult forwardTo nodeFinish onAssistantMessage { true })
    edge(sendToolResult forwardTo executeTool onToolCall { true })
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    return AIAgent(
        promptExecutor = executor,
        strategy = calculatorStrategy(),
        toolRegistry = calculatorToolRegistry(),
        installFeatures = installExtraFeatures,
    )
}
