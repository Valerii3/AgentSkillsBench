package koogbench.task04

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.nodeExecuteMultipleTools
import ai.koog.agents.core.dsl.extension.nodeLLMRequestMultiple
import ai.koog.agents.core.dsl.extension.nodeLLMSendMultipleToolResults
import ai.koog.agents.core.dsl.extension.onAssistantMessage
import ai.koog.agents.core.dsl.extension.onToolCall
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.asTools
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

@LLMDescription("Arithmetic tools for calculator tasks.")
public class CalculatorTools : ToolSet {
    @Tool
    @LLMDescription("Add two floats and return the sum as a string.")
    public fun plus(a: Float, b: Float): String = (a + b).toString()

    @Tool
    @LLMDescription("Subtract the second float from the first and return the difference as a string.")
    public fun minus(a: Float, b: Float): String = (a - b).toString()

    @Tool
    @LLMDescription("Multiply two floats and return the product as a string.")
    public fun multiply(a: Float, b: Float): String = (a * b).toString()

    @Tool
    @LLMDescription("Divide the first float by the second and return the quotient as a string.")
    public fun divide(a: Float, b: Float): String = (a / b).toString()
}

private const val CALCULATOR_SYSTEM_PROMPT = """
    You are a calculator assistant.
    Always use the arithmetic tools for any calculation.
    Do not perform arithmetic in the response text.
    If the user asks for multiple independent calculations, issue all applicable tool calls in the same assistant turn.
""".trimIndent()

private val calculatorStrategy = strategy<String, String>("calculator") {
    val request by nodeLLMRequestMultiple()
    val executeTools by nodeExecuteMultipleTools(true)
    val sendResults by nodeLLMSendMultipleToolResults()

    edge(nodeStart forwardTo request)
    edge(request forwardTo nodeFinish onAssistantMessage { true })
    edge(request forwardTo executeTools onToolCall { true })
    edge(executeTools forwardTo sendResults)
    edge(sendResults forwardTo nodeFinish onAssistantMessage { true })
    edge(sendResults forwardTo executeTools onToolCall { true })
}

public fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tools(CalculatorTools().asTools())
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4o,
        systemPrompt = CALCULATOR_SYSTEM_PROMPT,
        strategy = calculatorStrategy,
        toolRegistry = toolRegistry,
    ) {
        installExtraFeatures()
    }
}
