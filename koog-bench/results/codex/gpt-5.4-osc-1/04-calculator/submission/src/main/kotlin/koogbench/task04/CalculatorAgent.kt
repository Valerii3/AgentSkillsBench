package koogbench.task04

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.nodeExecuteTools
import ai.koog.agents.core.dsl.extension.nodeLLMRequest
import ai.koog.agents.core.dsl.extension.nodeLLMSendToolResults
import ai.koog.agents.core.dsl.extension.onTextMessage
import ai.koog.agents.core.dsl.extension.onToolCalls
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

@LLMDescription("Arithmetic tools for addition, subtraction, multiplication, and division.")
public class CalculatorTools : ToolSet {
    @Tool(customName = "plus")
    @LLMDescription("Adds two numbers.")
    public fun plus(
        @LLMDescription("The first number.") a: Float,
        @LLMDescription("The second number.") b: Float,
    ): String = (a + b).toString()

    @Tool(customName = "minus")
    @LLMDescription("Subtracts the second number from the first number.")
    public fun minus(
        @LLMDescription("The first number.") a: Float,
        @LLMDescription("The second number.") b: Float,
    ): String = (a - b).toString()

    @Tool(customName = "multiply")
    @LLMDescription("Multiplies two numbers.")
    public fun multiply(
        @LLMDescription("The first number.") a: Float,
        @LLMDescription("The second number.") b: Float,
    ): String = (a * b).toString()

    @Tool(customName = "divide")
    @LLMDescription("Divides the first number by the second number.")
    public fun divide(
        @LLMDescription("The dividend.") a: Float,
        @LLMDescription("The divisor.") b: Float,
    ): String = (a / b).toString()
}

public fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tools(CalculatorTools())
    }

    val graph = strategy<String, String>("calculator-agent") {
        val request by nodeLLMRequest()
        val executeTools by nodeExecuteTools(parallel = true)
        val continueWithResults by nodeLLMSendToolResults()

        edge(nodeStart forwardTo request)
        edge(request forwardTo executeTools onToolCalls { true })
        edge(request forwardTo nodeFinish onTextMessage { true })

        edge(executeTools forwardTo continueWithResults)

        edge(continueWithResults forwardTo executeTools onToolCalls { true })
        edge(continueWithResults forwardTo nodeFinish onTextMessage { true })
    }

    val config = AIAgentConfig(
        prompt = prompt("task04-calculator") {
            system(
                """
                You answer natural-language arithmetic questions.
                Use the available calculator tools for every arithmetic operation instead of calculating in your final response.
                You may call multiple independent tools in one step when the calculations are unrelated.
                For multi-step problems, use earlier tool results to decide the next tool calls.
                When you still need arithmetic results, respond with tool calls only and no explanatory prose.
                Only return natural-language text after all required calculations are complete.
                Return a concise natural-language answer that includes the computed results.
                """.trimIndent()
            )
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 20,
    )

    return AIAgent(
        promptExecutor = executor,
        agentConfig = config,
        strategy = graph,
        toolRegistry = toolRegistry,
    ) {
        installExtraFeatures()
    }
}
