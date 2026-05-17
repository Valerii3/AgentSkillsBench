package koogbench.task04

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.nodeExecuteMultipleTools
import ai.koog.agents.core.dsl.extension.nodeLLMRequestMultiple
import ai.koog.agents.core.dsl.extension.nodeLLMSendMultipleToolResults
import ai.koog.agents.core.dsl.extension.onAssistantMessage
import ai.koog.agents.core.dsl.extension.onMultipleToolCalls
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.asTools
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

@LLMDescription("Basic arithmetic tools for a calculator agent.")
class CalculatorTools : ToolSet {
    @Tool
    @LLMDescription("Add two numbers.")
    fun plus(
        @LLMDescription("The first number to add.") a: Float,
        @LLMDescription("The second number to add.") b: Float,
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
        @LLMDescription("The first factor.") a: Float,
        @LLMDescription("The second factor.") b: Float,
    ): String = (a * b).toString()

    @Tool
    @LLMDescription("Divide the first number by the second.")
    fun divide(
        @LLMDescription("The dividend.") a: Float,
        @LLMDescription("The divisor.") b: Float,
    ): String = (a / b).toString()
}

private val calculatorStrategy = strategy<String, String>("calculator-agent") {
    val request by nodeLLMRequestMultiple()
    val executeTools by nodeExecuteMultipleTools(parallelTools = true)
    val sendToolResults by nodeLLMSendMultipleToolResults()

    edge(nodeStart forwardTo request)
    edge((request forwardTo nodeFinish) transformed { it.first() } onAssistantMessage { true })
    edge((request forwardTo executeTools) onMultipleToolCalls { true })
    edge(executeTools forwardTo sendToolResults)
    edge((sendToolResults forwardTo nodeFinish) transformed { it.first() } onAssistantMessage { true })
    edge((sendToolResults forwardTo executeTools) onMultipleToolCalls { true })
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tools(CalculatorTools().asTools())
    }

    val agentConfig = AIAgentConfig(
        prompt = prompt("task04-calculator") {
            system(
                """
                You are a calculator.
                Always use the provided tools for every arithmetic operation.
                When the user asks for independent calculations, call the needed tools in parallel in the same step.
                For expressions that depend on earlier results, use tools sequentially until you can answer.
                Never do arithmetic directly in text.
                """.trimIndent()
            )
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 20,
    )

    return AIAgent(
        promptExecutor = executor,
        agentConfig = agentConfig,
        strategy = calculatorStrategy,
        toolRegistry = toolRegistry,
        installFeatures = installExtraFeatures,
    )
}
