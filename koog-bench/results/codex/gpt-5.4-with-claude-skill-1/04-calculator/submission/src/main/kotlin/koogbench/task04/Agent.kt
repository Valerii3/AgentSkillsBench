package koogbench.task04

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.builder.transformed
import ai.koog.agents.core.dsl.extension.nodeExecuteMultipleTools
import ai.koog.agents.core.dsl.extension.nodeLLMRequestMultiple
import ai.koog.agents.core.dsl.extension.nodeLLMSendMultipleToolResults
import ai.koog.agents.core.dsl.extension.onAssistantMessage
import ai.koog.agents.core.dsl.extension.onMultipleToolCalls
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.asTools
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

class CalculatorTools : ToolSet {
    @Tool
    fun plus(a: Float, b: Float): String = (a + b).toString()

    @Tool
    fun minus(a: Float, b: Float): String = (a - b).toString()

    @Tool
    fun multiply(a: Float, b: Float): String = (a * b).toString()

    @Tool
    fun divide(a: Float, b: Float): String = (a / b).toString()
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tools(CalculatorTools().asTools())
    }

    val calculatorStrategy = strategy<String, String>("calculator") {
        val callLLM by nodeLLMRequestMultiple()
        val executeTools by nodeExecuteMultipleTools(parallelTools = true)
        val sendToolResults by nodeLLMSendMultipleToolResults()

        edge(nodeStart forwardTo callLLM)

        edge(
            (callLLM forwardTo nodeFinish)
                transformed { it.first() }
                onAssistantMessage { true }
        )

        edge(
            (callLLM forwardTo executeTools)
                onMultipleToolCalls { true }
        )

        edge(executeTools forwardTo sendToolResults)

        edge(
            (sendToolResults forwardTo executeTools)
                onMultipleToolCalls { true }
        )

        edge(
            (sendToolResults forwardTo nodeFinish)
                transformed { it.first() }
                onAssistantMessage { true }
        )
    }

    val agentConfig = AIAgentConfig(
        prompt = prompt("calculator") {
            system(
                """
                You are a calculator agent.
                Never do arithmetic in plain text.
                Always use the provided arithmetic tools for every calculation step.
                When the request contains independent calculations, issue all relevant tool calls in the same step.
                After tool results arrive, either call more tools for remaining steps or return the final answer.
                """.trimIndent()
            )
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 20,
    )

    return AIAgent(
        promptExecutor = executor,
        strategy = calculatorStrategy,
        agentConfig = agentConfig,
        toolRegistry = toolRegistry,
        installFeatures = installExtraFeatures,
    )
}
