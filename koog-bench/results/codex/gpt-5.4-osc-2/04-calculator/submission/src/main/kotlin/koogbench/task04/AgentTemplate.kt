package koogbench.task04

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.nodeExecuteToolsAndGetResults
import ai.koog.agents.core.dsl.extension.nodeLLMRequestWithUserText
import ai.koog.agents.core.dsl.extension.nodeLLMSendToolResults
import ai.koog.agents.core.dsl.extension.onTextMessage
import ai.koog.agents.core.dsl.extension.onToolCalls
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.asTools
import ai.koog.prompt.executor.model.PromptExecutor

private const val SYSTEM_PROMPT = """
You answer arithmetic questions by using the available calculator tools.
Do not do arithmetic in your final response without calling tools first.
Use one tool call for a single operation.
Use multiple tool calls in the same step when calculations are independent.
For multi-step problems, use prior tool results and continue until the work is complete.
Return a concise natural language answer that includes the computed results.
"""

@LLMDescription("Calculator tools for arithmetic with floating point numbers.")
class CalculatorTools : ToolSet {
    @Tool
    @LLMDescription("Add two numbers.")
    fun plus(
        @LLMDescription("The first addend.") a: Float,
        @LLMDescription("The second addend.") b: Float,
    ): String = (a + b).toString()

    @Tool
    @LLMDescription("Subtract the second number from the first number.")
    fun minus(
        @LLMDescription("The value to subtract from.") a: Float,
        @LLMDescription("The value to subtract.") b: Float,
    ): String = (a - b).toString()

    @Tool
    @LLMDescription("Multiply two numbers.")
    fun multiply(
        @LLMDescription("The first factor.") a: Float,
        @LLMDescription("The second factor.") b: Float,
    ): String = (a * b).toString()

    @Tool
    @LLMDescription("Divide the first number by the second number.")
    fun divide(
        @LLMDescription("The dividend.") a: Float,
        @LLMDescription("The divisor.") b: Float,
    ): String = (a / b).toString()
}

private fun createToolRegistry(): ToolRegistry = ToolRegistry {
    tools(CalculatorTools().asTools())
}

private val calculatorStrategy = strategy<String, String>("calculator") {
    val request by nodeLLMRequestWithUserText()
    val executeTools by nodeExecuteToolsAndGetResults(parallel = true)
    val sendToolResults by nodeLLMSendToolResults()

    edge(nodeStart forwardTo request)
    edge(request forwardTo nodeFinish onTextMessage { true })
    edge(request forwardTo executeTools onToolCalls { true })
    edge(executeTools forwardTo sendToolResults)
    edge(sendToolResults forwardTo nodeFinish onTextMessage { true })
    edge(sendToolResults forwardTo executeTools onToolCalls { true })
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> =
    AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = calculatorStrategy,
        toolRegistry = createToolRegistry(),
        systemPrompt = SYSTEM_PROMPT.trimIndent(),
        maxIterations = 12,
        installFeatures = installExtraFeatures,
    )
