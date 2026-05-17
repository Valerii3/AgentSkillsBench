package koogbench.task04

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.nodeExecuteMultipleTools
import ai.koog.agents.core.dsl.extension.nodeLLMRequestMultiple
import ai.koog.agents.core.dsl.extension.nodeLLMSendMultipleToolResults
import ai.koog.agents.core.dsl.extension.onMultipleAssistantMessages
import ai.koog.agents.core.dsl.extension.onMultipleToolCalls
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.serialization.typeToken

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

private val calculatorStrategy = strategy<String, String>("calculator_parallel_tools") {
    val nodeCallLLM by nodeLLMRequestMultiple()
    val nodeExecuteTool by nodeExecuteMultipleTools(parallelTools = true)
    val nodeSendToolResult by nodeLLMSendMultipleToolResults()

    edge(nodeStart forwardTo nodeCallLLM)
    edge(nodeCallLLM forwardTo nodeExecuteTool onMultipleToolCalls { true })
    edge(
        nodeCallLLM forwardTo nodeFinish
            onMultipleAssistantMessages { true }
            transformed { messages -> messages.joinToString("\n") { it.content } }
    )

    edge(nodeExecuteTool forwardTo nodeSendToolResult)
    edge(nodeSendToolResult forwardTo nodeExecuteTool onMultipleToolCalls { true })
    edge(
        nodeSendToolResult forwardTo nodeFinish
            onMultipleAssistantMessages { true }
            transformed { messages -> messages.joinToString("\n") { it.content } }
    )
}

private val toolRegistry = ToolRegistry {
    tools(CalculatorTools().asTools())
}

private val agentConfig =
    AIAgentConfig.withSystemPrompt(
        prompt = """
            You are a calculator agent.
            Solve arithmetic tasks only by calling the provided tools.
            Never do arithmetic in plain text.
            If the user asks for independent calculations that can be done together, issue all needed tool calls in the same step.
            For multi-step expressions, use tool results and continue until the full answer is ready.
            Return only the final result or results.
        """.trimIndent(),
        llm = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 20,
    )

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> =
    GraphAIAgent(
        inputType = typeToken<String>(),
        outputType = typeToken<String>(),
        promptExecutor = executor,
        agentConfig = agentConfig,
        strategy = calculatorStrategy,
        toolRegistry = toolRegistry,
        installFeatures = installExtraFeatures,
    )
