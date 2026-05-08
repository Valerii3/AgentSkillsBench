package koogbench.task04

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.nodeExecuteMultipleTools
import ai.koog.agents.core.dsl.extension.nodeLLMRequestMultiple
import ai.koog.agents.core.dsl.extension.nodeLLMSendMultipleToolResults
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.tools
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

@LLMDescription("Tools for performing basic arithmetic.")
class CalculatorTools : ToolSet {
    @Tool
    @LLMDescription("Add two numbers. Use when the user asks for a sum or total.")
    fun plus(
        @LLMDescription("First addend.") a: Float,
        @LLMDescription("Second addend.") b: Float,
    ): String = (a + b).toString()

    @Tool
    @LLMDescription("Subtract the second number from the first. Use when the user asks for a difference or remainder.")
    fun minus(
        @LLMDescription("The value to subtract from.") a: Float,
        @LLMDescription("The value to subtract.") b: Float,
    ): String = (a - b).toString()

    @Tool
    @LLMDescription("Multiply two numbers. Use when the user asks for a product, times, or scaling.")
    fun multiply(
        @LLMDescription("First factor.") a: Float,
        @LLMDescription("Second factor.") b: Float,
    ): String = (a * b).toString()

    @Tool
    @LLMDescription("Divide the first number by the second. Use when the user asks for a quotient, ratio, or per-unit value.")
    fun divide(
        @LLMDescription("Dividend.") a: Float,
        @LLMDescription("Divisor.") b: Float,
    ): String = (a / b).toString()
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tools(CalculatorTools())
    }

    val calculatorStrategy = strategy<String, String>("calculator") {
        val requestTools by nodeLLMRequestMultiple()
        val executeTools by nodeExecuteMultipleTools(parallel = true)
        val sendToolResults by nodeLLMSendMultipleToolResults()

        edge(nodeStart forwardTo requestTools)
        edge(requestTools forwardTo executeTools onToolCall { true })
        edge(requestTools forwardTo nodeFinish onAssistantMessage { true })
        edge(executeTools forwardTo sendToolResults)
        edge(sendToolResults forwardTo executeTools onToolCall { true })
        edge(sendToolResults forwardTo nodeFinish onAssistantMessage { true })
    }

    return AIAgent(
        promptExecutor = executor,
        strategy = calculatorStrategy,
        agentConfig = AIAgentConfig(
            prompt = prompt("calculator-agent") {
                system(
                    """
                    You are a calculator assistant.
                    Use the calculator tools for every arithmetic operation.
                    Do not do arithmetic directly in the final response.
                    Answer concisely in natural language.
                    """.trimIndent(),
                )
            },
            model = OpenAIModels.Chat.GPT4oMini,
            maxAgentIterations = 20,
        ),
        toolRegistry = toolRegistry,
    ) {
        installExtraFeatures()
    }
}
