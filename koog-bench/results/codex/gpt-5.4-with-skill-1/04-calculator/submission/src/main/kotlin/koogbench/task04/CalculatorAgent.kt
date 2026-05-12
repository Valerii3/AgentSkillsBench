package koogbench.task04

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.nodeExecuteMultipleTools
import ai.koog.agents.core.dsl.extension.nodeExecuteTool
import ai.koog.agents.core.dsl.extension.nodeLLMRequest
import ai.koog.agents.core.dsl.extension.nodeLLMSendMultipleToolResults
import ai.koog.agents.core.dsl.extension.nodeLLMSendToolResult
import ai.koog.agents.core.dsl.extension.onAssistantMessage
import ai.koog.agents.core.dsl.extension.onMultipleToolCalls
import ai.koog.agents.core.dsl.extension.onToolCall
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.tools
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

private const val SYSTEM_PROMPT = """
You are a calculator assistant.
Interpret natural-language arithmetic requests and answer in natural language.
Always use the provided arithmetic tools for every numeric calculation.
Do not do arithmetic in the final response without tool results.
If a request contains several independent calculations, call all needed tools in one step.
If a calculation depends on an earlier result, continue with follow-up tool calls after receiving tool output.
Use only these operations when needed: plus, minus, multiply, divide.
"""

@LLMDescription("Basic arithmetic tools. Every tool accepts Float-compatible values and returns the result as text.")
private class CalculatorTools : ToolSet {
    @Tool(customName = "plus")
    @LLMDescription("Add two numbers.")
    fun plus(
        @LLMDescription("The first number.") a: Float,
        @LLMDescription("The second number.") b: Float,
    ): String = (a + b).toString()

    @Tool(customName = "minus")
    @LLMDescription("Subtract the second number from the first.")
    fun minus(
        @LLMDescription("The first number.") a: Float,
        @LLMDescription("The second number.") b: Float,
    ): String = (a - b).toString()

    @Tool(customName = "multiply")
    @LLMDescription("Multiply two numbers.")
    fun multiply(
        @LLMDescription("The first number.") a: Float,
        @LLMDescription("The second number.") b: Float,
    ): String = (a * b).toString()

    @Tool(customName = "divide")
    @LLMDescription("Divide the first number by the second.")
    fun divide(
        @LLMDescription("The numerator.") a: Float,
        @LLMDescription("The denominator.") b: Float,
    ): String = (a / b).toString()
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String> {
    val calculatorStrategy = strategy<String, String>("calculator-agent") {
        val requestModel by nodeLLMRequest(name = "requestModel", allowToolCalls = true)
        val executeTool by nodeExecuteTool(name = "executeTool")
        val executeMultipleTools by nodeExecuteMultipleTools(
            name = "executeMultipleTools",
            parallel = true,
        )
        val sendToolResult by nodeLLMSendToolResult(name = "sendToolResult")
        val sendMultipleToolResults by nodeLLMSendMultipleToolResults(name = "sendMultipleToolResults")

        edge(nodeStart forwardTo requestModel)

        edge(requestModel forwardTo nodeFinish onAssistantMessage { true })
        edge(requestModel forwardTo executeMultipleTools onMultipleToolCalls { true })
        edge(requestModel forwardTo executeTool onToolCall { true })

        edge(executeTool forwardTo sendToolResult)
        edge(sendToolResult forwardTo nodeFinish onAssistantMessage { true })
        edge(sendToolResult forwardTo executeMultipleTools onMultipleToolCalls { true })
        edge(sendToolResult forwardTo executeTool onToolCall { true })

        edge(executeMultipleTools forwardTo sendMultipleToolResults)
        edge(sendMultipleToolResults forwardTo nodeFinish onAssistantMessage { true })
        edge(sendMultipleToolResults forwardTo executeMultipleTools onMultipleToolCalls { true })
        edge(sendMultipleToolResults forwardTo executeTool onToolCall { true })
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = calculatorStrategy,
        toolRegistry = ToolRegistry { tools(CalculatorTools()) },
        systemPrompt = SYSTEM_PROMPT.trimIndent(),
        maxIterations = 16,
        installFeatures = {
            @Suppress("UNCHECKED_CAST")
            (this as GraphAIAgent.FeatureContext).installExtraFeatures()
        },
    )
}
