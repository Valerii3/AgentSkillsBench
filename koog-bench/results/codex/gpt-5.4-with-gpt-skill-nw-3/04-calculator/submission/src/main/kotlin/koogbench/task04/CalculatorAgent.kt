package koogbench.task04

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.onCondition
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.builder.transformed
import ai.koog.agents.core.dsl.extension.nodeExecuteMultipleTools
import ai.koog.agents.core.dsl.extension.nodeLLMRequestMultiple
import ai.koog.agents.core.dsl.extension.nodeLLMSendMultipleToolResults
import ai.koog.agents.core.dsl.extension.onMultipleToolCalls
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.message.Message
import kotlin.reflect.typeOf

private const val SYSTEM_PROMPT = """
You are a calculator assistant.
Use the provided arithmetic tools for every numeric operation. Do not compute arithmetic directly in plain text.
Available tools:
- plus(a, b)
- minus(a, b)
- multiply(a, b)
- divide(a, b)

Rules:
- For a single calculation, call the needed tool or tools and then answer naturally.
- For dependent multi-step work, call tools step by step, using earlier tool results as later inputs.
- For multiple independent calculations, issue all independent tool calls in the same LLM step so they can run in parallel.
- Keep answers concise and directly state the result or results.
- If division is requested, use the divide tool even when the answer seems obvious.
"""

@LLMDescription("Deterministic arithmetic tools for addition, subtraction, multiplication, and division.")
private class CalculatorTools : ToolSet {
    @Tool(customName = "plus")
    @LLMDescription("Adds two floating-point numbers and returns the result as text.")
    fun plus(
        @LLMDescription("The first addend.") a: Float,
        @LLMDescription("The second addend.") b: Float,
    ): String = (a + b).toString()

    @Tool(customName = "minus")
    @LLMDescription("Subtracts the second floating-point number from the first and returns the result as text.")
    fun minus(
        @LLMDescription("The starting value.") a: Float,
        @LLMDescription("The value to subtract.") b: Float,
    ): String = (a - b).toString()

    @Tool(customName = "multiply")
    @LLMDescription("Multiplies two floating-point numbers and returns the result as text.")
    fun multiply(
        @LLMDescription("The first factor.") a: Float,
        @LLMDescription("The second factor.") b: Float,
    ): String = (a * b).toString()

    @Tool(customName = "divide")
    @LLMDescription("Divides the first floating-point number by the second and returns the result as text.")
    fun divide(
        @LLMDescription("The dividend.") a: Float,
        @LLMDescription("The divisor.") b: Float,
    ): String = (a / b).toString()
}

private val calculatorToolRegistry = ToolRegistry {
    tools(CalculatorTools())
}

private fun List<Message.Response>.isFinalResponse(): Boolean =
    none { it is Message.Tool.Call }

private fun List<Message.Response>.assistantAnswerText(): String =
    filterIsInstance<Message.Assistant>()
        .joinToString(separator = "\n") { it.content }
        .trim()
        .ifEmpty { "I couldn't complete the calculation." }

@OptIn(ExperimentalStdlibApi::class)
fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val calculatorStrategy = strategy<String, String>("task04-calculator") {
        val requestWork by nodeLLMRequestMultiple("requestWork")
        val executeTools by nodeExecuteMultipleTools(
            name = "executeTools",
            parallelTools = true,
        )
        val sendToolResults by nodeLLMSendMultipleToolResults("sendToolResults")

        edge(nodeStart forwardTo requestWork)

        edge(
            requestWork forwardTo executeTools onMultipleToolCalls { toolCalls ->
                toolCalls.isNotEmpty()
            },
        )
        edge(
            requestWork forwardTo nodeFinish
                onCondition { responses -> responses.isFinalResponse() }
                transformed { responses -> responses.assistantAnswerText() },
        )

        edge(executeTools forwardTo sendToolResults)

        edge(
            sendToolResults forwardTo executeTools onMultipleToolCalls { toolCalls ->
                toolCalls.isNotEmpty()
            },
        )
        edge(
            sendToolResults forwardTo nodeFinish
                onCondition { responses -> responses.isFinalResponse() }
                transformed { responses -> responses.assistantAnswerText() },
        )
    }

    val agentConfig = AIAgentConfig(
        prompt = prompt("task04-calculator") {
            system(SYSTEM_PROMPT.trimIndent())
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 12,
    )

    return GraphAIAgent(
        inputType = typeOf<String>(),
        outputType = typeOf<String>(),
        promptExecutor = executor,
        agentConfig = agentConfig,
        strategy = calculatorStrategy,
        toolRegistry = calculatorToolRegistry,
        installFeatures = installExtraFeatures,
    )
}
