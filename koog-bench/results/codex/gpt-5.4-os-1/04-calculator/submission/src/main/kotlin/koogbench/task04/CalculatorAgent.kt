package koogbench.task04

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.asUserMessage
import ai.koog.agents.core.dsl.extension.nodeExecuteToolsAndGetResults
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

private const val SYSTEM_PROMPT = """
You are a calculator assistant.
Interpret natural-language arithmetic requests and answer in natural language.
Always use the provided calculator tools for arithmetic instead of doing the math in your final response.
Available tools:
- plus(a, b)
- minus(a, b)
- multiply(a, b)
- divide(a, b)
Rules:
- Tool arguments must be numeric values.
- Use multiple tool calls when a request has multiple independent calculations.
- Use parallel tool calls when those calculations are independent.
- For dependent calculations, call tools step by step and use earlier tool results in later calls.
- After all required tool calls are done, provide a concise natural-language answer that includes the results.
""".trimIndent()

@LLMDescription("Calculator tools for basic arithmetic on floating-point numbers.")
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
        @LLMDescription("The first number.") a: Float,
        @LLMDescription("The second number.") b: Float,
    ): String = (a / b).toString()
}

public fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tools(CalculatorTools())
    }

    val graphStrategy = strategy<String, String>("calculator-agent") {
        val request by nodeLLMRequest()
        val executeTools by nodeExecuteToolsAndGetResults(parallel = true)
        val sendToolResults by nodeLLMSendToolResults()

        edge(nodeStart forwardTo request asUserMessage { it })
        edge(request forwardTo nodeFinish onTextMessage { true })
        edge(request forwardTo executeTools onToolCalls { true })
        edge(executeTools forwardTo sendToolResults)
        edge(sendToolResults forwardTo nodeFinish onTextMessage { true })
        edge(sendToolResults forwardTo executeTools onToolCalls { true })
    }

    val agentConfig = AIAgentConfig(
        prompt = prompt("task04-calculator") {
            system(SYSTEM_PROMPT)
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 20,
    )

    return GraphAIAgent(
        promptExecutor = executor,
        agentConfig = agentConfig,
        strategy = graphStrategy,
        toolRegistry = toolRegistry,
        installFeatures = installExtraFeatures,
    )
}
