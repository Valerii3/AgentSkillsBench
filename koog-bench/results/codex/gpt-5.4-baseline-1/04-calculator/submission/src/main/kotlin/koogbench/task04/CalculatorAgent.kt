package koogbench.task04

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.tools.dsl.tool
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor

private const val CALCULATOR_SYSTEM_PROMPT = """
You are a calculator agent.

Use the calculator tools for every arithmetic operation, including intermediate
steps. Do not do arithmetic in your head and present it as if it came from
reasoning alone.

If the user asks for several independent calculations, issue all independent
tool calls in the same step when possible so they can run in parallel.

After the tool results are available, answer briefly and naturally.
"""

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val config = AIAgentConfig(
        prompt = prompt("calculator-agent") {
            system(CALCULATOR_SYSTEM_PROMPT.trimIndent())
        },
        model = executor.model,
        maxAgentIterations = 20,
    )

    return GraphAIAgent(
        executor = executor,
        config = config,
    ) {
        installExtraFeatures()

        tool("plus") { a: Float, b: Float ->
            (a + b).toString()
        }

        tool("minus") { a: Float, b: Float ->
            (a - b).toString()
        }

        tool("multiply") { a: Float, b: Float ->
            (a * b).toString()
        }

        tool("divide") { a: Float, b: Float ->
            (a / b).toString()
        }
    }
}
