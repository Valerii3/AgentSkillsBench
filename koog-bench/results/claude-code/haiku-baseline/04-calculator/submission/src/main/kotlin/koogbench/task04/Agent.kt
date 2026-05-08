package koogbench.task04

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.graph.GraphBuilder
import ai.koog.agents.core.tool.Tool
import ai.koog.agents.core.tool.ToolResult
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val config = AIAgentConfig(
        prompt = prompt("calculator") {
            system("""You are a helpful calculator assistant.
When users ask arithmetic questions, use the available calculator tools to compute the answers.
You can make multiple tool calls in sequence or in parallel as needed.
Return clear, natural language answers based on the tool results.""".trimIndent())
        },
        model = executor.getModel(),
        maxAgentIterations = 20
    )

    val graph = GraphBuilder()
        .addTool(Tool("plus", "Add two numbers", mapOf("a" to "float", "b" to "float")) { args ->
            val a = args["a"].toString().toFloat()
            val b = args["b"].toString().toFloat()
            ToolResult(text = (a + b).toString())
        })
        .addTool(Tool("minus", "Subtract two numbers", mapOf("a" to "float", "b" to "float")) { args ->
            val a = args["a"].toString().toFloat()
            val b = args["b"].toString().toFloat()
            ToolResult(text = (a - b).toString())
        })
        .addTool(Tool("multiply", "Multiply two numbers", mapOf("a" to "float", "b" to "float")) { args ->
            val a = args["a"].toString().toFloat()
            val b = args["b"].toString().toFloat()
            ToolResult(text = (a * b).toString())
        })
        .addTool(Tool("divide", "Divide two numbers", mapOf("a" to "float", "b" to "float")) { args ->
            val a = args["a"].toString().toFloat()
            val b = args["b"].toString().toFloat()
            ToolResult(text = (a / b).toString())
        })
        .build()

    val agent = GraphAIAgent(config, graph, executor)
    // Apply the features callback using the agent as the receiver context
    installExtraFeatures(agent as GraphAIAgent.FeatureContext)
    return agent
}
