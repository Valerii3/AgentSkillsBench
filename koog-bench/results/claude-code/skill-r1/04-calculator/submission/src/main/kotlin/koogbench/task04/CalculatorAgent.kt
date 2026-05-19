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
import ai.koog.agents.core.tools.reflect.tools
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.llms.SingleLLMPromptExecutor
import ai.koog.prompt.executor.model.PromptExecutor

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {

    // Calculator tools using annotation-based approach
    @LLMDescription("Calculator tools for basic arithmetic operations")
    class CalculatorTools : ToolSet {
        @Tool
        @LLMDescription("Add two numbers and return the sum")
        fun plus(
            @LLMDescription("First number") a: Float,
            @LLMDescription("Second number") b: Float
        ): String = "${a + b}"

        @Tool
        @LLMDescription("Subtract the second number from the first")
        fun minus(
            @LLMDescription("First number") a: Float,
            @LLMDescription("Second number") b: Float
        ): String = "${a - b}"

        @Tool
        @LLMDescription("Multiply two numbers")
        fun multiply(
            @LLMDescription("First number") a: Float,
            @LLMDescription("Second number") b: Float
        ): String = "${a * b}"

        @Tool
        @LLMDescription("Divide the first number by the second")
        fun divide(
            @LLMDescription("First number") a: Float,
            @LLMDescription("Second number") b: Float
        ): String = "${a / b}"
    }

    // Create tool registry
    val toolRegistry = ToolRegistry {
        tools(CalculatorTools())
    }

    // Create graph-based strategy supporting:
    // - single tool call
    // - sequential dependent tool calls
    // - multiple independent tool calls executed in parallel
    val strategy = strategy<String, String>("calculator-strategy") {
        val llmRequest by nodeLLMRequest()
        val executeTools by nodeExecuteMultipleTools()
        val sendResults by nodeLLMSendMultipleToolResults()

        // Start by requesting LLM to analyze the user query
        edge(nodeStart forwardTo llmRequest)

        // If LLM responds without tool calls, we're done
        edge(llmRequest forwardTo nodeFinish onAssistantMessage { true })

        // If LLM decides to call tools, execute them (supports parallel execution)
        edge(llmRequest forwardTo executeTools onMultipleToolCalls { true })

        // After tool execution, send results back to LLM
        edge(executeTools forwardTo sendResults)

        // If no more tool calls, finish
        edge(sendResults forwardTo nodeFinish onAssistantMessage { true })

        // If more tool calls needed (sequential/dependent), loop back
        edge(sendResults forwardTo executeTools onMultipleToolCalls { true })
    }

    // Extract the LLModel from the executor
    val model = (executor as? SingleLLMPromptExecutor)?.model
        ?: throw IllegalArgumentException("PromptExecutor must be a SingleLLMPromptExecutor with an accessible model")

    // Create agent configuration
    val agentConfig = AIAgentConfig(
        prompt = prompt("calculator-agent") {
            system("""You are a helpful calculator assistant.
                |When the user asks a math question, determine which arithmetic operations are needed.
                |Use the available calculator tools (plus, minus, multiply, divide) to perform the calculations.
                |Always use tools for arithmetic instead of calculating directly in your response.
                |Provide clear, natural language answers based on the tool results.""".trimMargin())
        },
        model = model,
        maxAgentIterations = 20
    )

    // Build and return the agent
    return AIAgent(
        promptExecutor = executor,
        agentConfig = agentConfig,
        strategy = strategy,
        toolRegistry = toolRegistry,
        id = "calculator-agent",
        installFeatures = installExtraFeatures
    )
}
