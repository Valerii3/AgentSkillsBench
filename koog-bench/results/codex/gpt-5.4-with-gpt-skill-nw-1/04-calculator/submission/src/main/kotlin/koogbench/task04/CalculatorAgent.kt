package koogbench.task04

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.edge.forwardTo
import ai.koog.agents.core.dsl.builder.edge.onAssistantMessage
import ai.koog.agents.core.dsl.builder.edge.onMultipleToolCalls
import ai.koog.agents.core.dsl.builder.edge.onToolCall
import ai.koog.agents.core.dsl.builder.node.nodeExecuteMultipleTools
import ai.koog.agents.core.dsl.builder.node.nodeExecuteTool
import ai.koog.agents.core.dsl.builder.node.nodeFinish
import ai.koog.agents.core.dsl.builder.node.nodeLLMRequest
import ai.koog.agents.core.dsl.builder.node.nodeLLMSendMultipleToolResults
import ai.koog.agents.core.dsl.builder.node.nodeLLMSendToolResult
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.ToolSet
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.prompt.executor.model.PromptExecutor

private const val SYSTEM_PROMPT = """
You are a calculator assistant.
Use calculator tools for every arithmetic result instead of doing math in plain text.
You may need one tool call, a chain of dependent tool calls, or several independent tool calls.
When multiple independent calculations are requested, you may call multiple tools in the same step.
Return a concise natural language answer after the required tool calls are complete.
"""

@LLMDescription("Arithmetic tools for addition, subtraction, multiplication, and division.")
class CalculatorTools : ToolSet {
    @Tool
    @LLMDescription("Add two numbers.")
    fun plus(
        @LLMDescription("The first number.") a: Float,
        @LLMDescription("The second number.") b: Float,
    ): String = (a + b).toString()

    @Tool
    @LLMDescription("Subtract the second number from the first.")
    fun minus(
        @LLMDescription("The number to subtract from.") a: Float,
        @LLMDescription("The number to subtract.") b: Float,
    ): String = (a - b).toString()

    @Tool
    @LLMDescription("Multiply two numbers.")
    fun multiply(
        @LLMDescription("The first number.") a: Float,
        @LLMDescription("The second number.") b: Float,
    ): String = (a * b).toString()

    @Tool
    @LLMDescription("Divide the first number by the second.")
    fun divide(
        @LLMDescription("The dividend.") a: Float,
        @LLMDescription("The divisor.") b: Float,
    ): String =
        if (b == 0f) {
            "Division by zero is undefined"
        } else {
            (a / b).toString()
        }
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val calculatorStrategy = strategy<String, String>("calculator-agent") {
        val llmRequest by nodeLLMRequest()
        val executeTool by nodeExecuteTool()
        val sendToolResult by nodeLLMSendToolResult()
        val executeMultipleTools by nodeExecuteMultipleTools()
        val sendMultipleToolResults by nodeLLMSendMultipleToolResults()
        val finish by nodeFinish()

        edge(nodeStart forwardTo llmRequest)
        edge(llmRequest forwardTo finish onAssistantMessage())
        edge(llmRequest forwardTo executeTool onToolCall())
        edge(llmRequest forwardTo executeMultipleTools onMultipleToolCalls())
        edge(executeTool forwardTo sendToolResult)
        edge(sendToolResult forwardTo llmRequest)
        edge(executeMultipleTools forwardTo sendMultipleToolResults)
        edge(sendMultipleToolResults forwardTo llmRequest)
    }

    return GraphAIAgent(
        promptExecutor = executor,
        systemPrompt = SYSTEM_PROMPT.trimIndent(),
        strategy = calculatorStrategy,
        toolRegistry = ToolRegistry {
            tools(CalculatorTools())
        },
    ) {
        installExtraFeatures()
    }
}
