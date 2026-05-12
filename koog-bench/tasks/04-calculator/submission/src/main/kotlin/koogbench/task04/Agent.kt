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

@LLMDescription("Calculator tools for arithmetic operations")
class CalculatorToolSet : ToolSet {
    @Tool("plus")
    @LLMDescription("Add two numbers.")
    fun plus(a: Float, b: Float): String = (a + b).toString()

    @Tool("minus")
    @LLMDescription("Subtract b from a.")
    fun minus(a: Float, b: Float): String = (a - b).toString()

    @Tool("multiply")
    @LLMDescription("Multiply two numbers.")
    fun multiply(a: Float, b: Float): String = (a * b).toString()

    @Tool("divide")
    @LLMDescription("Divide a by b.")
    fun divide(a: Float, b: Float): String = (a / b).toString()
}

private fun createToolRegistry(): ToolRegistry =
    ToolRegistry {
        tools(CalculatorToolSet().asTools())
    }

private val calculatorStrategy = strategy<String, String>("calculator") {
    val request by nodeLLMRequest()
    val executeTool by nodeExecuteTool()
    val sendToolResult by nodeLLMSendToolResult()

    edge(nodeStart forwardTo request)
    edge(request forwardTo nodeFinish onAssistantMessage { true })
    edge(request forwardTo executeTool onToolCall { true })
    edge(executeTool forwardTo sendToolResult)
    edge(sendToolResult forwardTo nodeFinish onAssistantMessage { true })
    edge(sendToolResult forwardTo executeTool onToolCall { true })
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = createToolRegistry()

    return AIAgent<String, String>(
        promptExecutor = executor,
        strategy = calculatorStrategy,
        toolRegistry = toolRegistry,
    ) {
        installExtraFeatures()
    }
}
