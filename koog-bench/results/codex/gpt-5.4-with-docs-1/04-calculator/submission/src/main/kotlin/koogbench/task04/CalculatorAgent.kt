package koogbench.task04

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.*
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.params.LLMParams

@LLMDescription("Tools for basic arithmetic operations.")
class CalculatorTools : ToolSet {
    @Tool
    @LLMDescription("Add two numbers and return the sum as text.")
    fun plus(
        @LLMDescription("The first number.") a: Float,
        @LLMDescription("The second number.") b: Float,
    ): String = (a + b).toString()

    @Tool
    @LLMDescription("Subtract the second number from the first and return the result as text.")
    fun minus(
        @LLMDescription("The first number.") a: Float,
        @LLMDescription("The second number.") b: Float,
    ): String = (a - b).toString()

    @Tool
    @LLMDescription("Multiply two numbers and return the product as text.")
    fun multiply(
        @LLMDescription("The first number.") a: Float,
        @LLMDescription("The second number.") b: Float,
    ): String = (a * b).toString()

    @Tool
    @LLMDescription("Divide the first number by the second and return the quotient as text.")
    fun divide(
        @LLMDescription("The dividend.") a: Float,
        @LLMDescription("The divisor.") b: Float,
    ): String = if (b == 0f) {
        "ERROR: Division by zero"
    } else {
        (a / b).toString()
    }
}

private val calculatorStrategy = strategy<String, String>("task04-calculator") {
    val requestCalculation by nodeLLMRequestMultiple()
    val executeCalculations by nodeExecuteMultipleTools(parallelTools = true)
    val sendResults by nodeLLMSendMultipleToolResults()

    edge(nodeStart forwardTo requestCalculation)

    edge(
        (requestCalculation forwardTo nodeFinish)
            transformed { it.first() }
            onAssistantMessage { true }
    )

    edge(
        (requestCalculation forwardTo executeCalculations)
            onMultipleToolCalls { true }
    )

    edge(executeCalculations forwardTo sendResults)

    edge(
        (sendResults forwardTo nodeFinish)
            transformed { it.first() }
            onAssistantMessage { true }
    )

    edge(
        (sendResults forwardTo executeCalculations)
            onMultipleToolCalls { true }
    )
}

private val calculatorToolRegistry = ToolRegistry {
    tools(CalculatorTools())
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val config = AIAgentConfig(
        prompt = prompt(
            id = "task04-calculator",
            params = LLMParams(temperature = 0.0),
        ) {
            system(
                """
                You answer natural-language arithmetic questions.
                Always use the provided arithmetic tools for every calculation.
                If several independent calculations can be performed at the same time, request them together.
                If a later calculation depends on earlier tool outputs, continue with additional tool calls.
                After all tool calls are complete, reply in natural language and summarize the results clearly.
                """.trimIndent()
            )
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 20,
    )

    return AIAgent(
        promptExecutor = executor,
        strategy = calculatorStrategy,
        agentConfig = config,
        toolRegistry = calculatorToolRegistry,
    ) {
        installExtraFeatures()
    }
}
