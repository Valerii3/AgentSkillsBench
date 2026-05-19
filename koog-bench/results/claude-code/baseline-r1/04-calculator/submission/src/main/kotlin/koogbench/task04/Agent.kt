package koogbench.task04

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.features.tools.feature.tool
import ai.koog.prompt.executor.model.PromptExecutor

fun plus(a: Float, b: Float): String = (a + b).toString()
fun minus(a: Float, b: Float): String = (a - b).toString()
fun multiply(a: Float, b: Float): String = (a * b).toString()
fun divide(a: Float, b: Float): String = (a / b).toString()

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val systemPrompt = """
        You are a helpful calculator assistant. The user will ask you math questions.
        You have access to tools for arithmetic operations: plus, minus, multiply, and divide.

        For each question, determine what calculations need to be done and call the appropriate tools.
        You can make multiple tool calls in parallel if they are independent.
        You can also make sequential calls if one depends on another.

        After getting the results from the tools, provide a natural language answer to the user's question.
    """.trimIndent()

    val tools = listOf(
        tool("plus", "Add two numbers") { a: Float, b: Float -> plus(a, b) },
        tool("minus", "Subtract two numbers") { a: Float, b: Float -> minus(a, b) },
        tool("multiply", "Multiply two numbers") { a: Float, b: Float -> multiply(a, b) },
        tool("divide", "Divide two numbers") { a: Float, b: Float -> divide(a, b) }
    )

    val agent = GraphAIAgent.builder<String, String>()
        .systemPrompt(systemPrompt)
        .executor(executor)
        .tools(tools)
        .build()

    agent.installFeatures(installExtraFeatures)

    return agent
}
