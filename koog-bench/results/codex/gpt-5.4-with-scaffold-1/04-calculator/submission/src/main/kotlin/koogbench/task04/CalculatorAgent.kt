package koogbench.task04

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.node
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.nodeExecuteMultipleTools
import ai.koog.agents.core.dsl.extension.nodeLLMRequestMultiple
import ai.koog.agents.core.dsl.extension.nodeLLMSendMultipleToolResults
import ai.koog.agents.core.dsl.extension.onMultipleToolCalls
import ai.koog.agents.core.tools.SimpleTool
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.message.Message
import ai.koog.serialization.typeToken
import kotlinx.serialization.Serializable

private const val SYSTEM_PROMPT = """
You are a calculator agent.
Use the calculator tools for every arithmetic operation instead of computing in plain text.
Do not provide a final numeric answer until the required arithmetic has been completed with tools.
If the user asks for multiple independent calculations, call all needed tools in the same step.
If the user asks for a dependent multi-step calculation, call tools step by step and use prior tool results for later steps.
After all arithmetic is complete, answer naturally and include the computed results.
"""

@Serializable
private data class BinaryMathArgs(
    @LLMDescription("The first numeric operand.")
    val a: Float,
    @LLMDescription("The second numeric operand.")
    val b: Float,
)

private abstract class BinaryMathTool(
    name: String,
    description: String,
) : SimpleTool<BinaryMathArgs>(
    argsType = typeToken<BinaryMathArgs>(),
    name = name,
    description = description,
) {
    final override suspend fun execute(args: BinaryMathArgs): String = compute(args.a, args.b).toString()

    protected abstract fun compute(a: Float, b: Float): Float
}

private object PlusTool : BinaryMathTool(
    name = "plus",
    description = "Add a and b and return the numeric sum as text.",
) {
    override fun compute(a: Float, b: Float): Float = a + b
}

private object MinusTool : BinaryMathTool(
    name = "minus",
    description = "Subtract b from a and return the numeric difference as text.",
) {
    override fun compute(a: Float, b: Float): Float = a - b
}

private object MultiplyTool : BinaryMathTool(
    name = "multiply",
    description = "Multiply a by b and return the numeric product as text.",
) {
    override fun compute(a: Float, b: Float): Float = a * b
}

private object DivideTool : BinaryMathTool(
    name = "divide",
    description = "Divide a by b and return the numeric quotient as text.",
) {
    override fun compute(a: Float, b: Float): Float = a / b
}

private fun calculatorTools(): ToolRegistry = ToolRegistry {
    tool(PlusTool)
    tool(MinusTool)
    tool(MultiplyTool)
    tool(DivideTool)
}

private fun calculatorStrategy() = strategy<String, String>("calculator-graph") {
    val request by nodeLLMRequestMultiple(name = "request")
    val executeTools by nodeExecuteMultipleTools(
        name = "executeTools",
        parallelTools = true,
    )
    val continueWithResults by nodeLLMSendMultipleToolResults(name = "continueWithResults")
    val finalize by node<List<Message.Response>, String>(name = "finalize") { responses ->
        val assistantText = responses
            .filterIsInstance<Message.Assistant>()
            .joinToString("\n") { it.content.trim() }
            .trim()

        if (assistantText.isNotEmpty()) {
            assistantText
        } else {
            responses
                .joinToString("\n") { it.content.trim() }
                .trim()
                .ifEmpty { "I could not produce a final answer." }
        }
    }

    nodeStart then request

    edge((request forwardTo executeTools) onMultipleToolCalls { true })
    edge(request forwardTo finalize)

    executeTools then continueWithResults

    edge((continueWithResults forwardTo executeTools) onMultipleToolCalls { true })
    edge(continueWithResults forwardTo finalize)

    finalize then nodeFinish
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> =
    AIAgent.builder()
        .promptExecutor(executor)
        .llmModel(OpenAIModels.Chat.GPT4oMini)
        .systemPrompt(SYSTEM_PROMPT.trimIndent())
        .maxIterations(24)
        .toolRegistry(calculatorTools())
        .graphStrategy(calculatorStrategy())
        .install(installExtraFeatures)
        .build()
