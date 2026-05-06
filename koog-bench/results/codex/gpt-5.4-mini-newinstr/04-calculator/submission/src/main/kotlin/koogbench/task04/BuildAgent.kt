package koogbench.task04

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.context.AIAgentGraphContextBase
import ai.koog.agents.core.dsl.builder.node
import ai.koog.agents.core.dsl.extension.onIsInstance
import ai.koog.agents.core.tools.Tool
import ai.koog.agents.core.tools.ToolArgs
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.message.Message
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.serializer

@Serializable
private data class BinaryArgs(val a: Float, val b: Float) : ToolArgs

private abstract class BinaryFloatTool(
    name: String,
    description: String,
) : Tool<BinaryArgs, String>(
    BinaryArgs.serializer(),
    String.serializer(),
    name,
    description,
) {
    protected abstract fun apply(a: Float, b: Float): Float

    override suspend fun execute(args: BinaryArgs): String = apply(args.a, args.b).toString()
}

private object PlusTool : BinaryFloatTool("plus", "Add a and b.") {
    override fun apply(a: Float, b: Float): Float = a + b
}

private object MinusTool : BinaryFloatTool("minus", "Subtract b from a.") {
    override fun apply(a: Float, b: Float): Float = a - b
}

private object MultiplyTool : BinaryFloatTool("multiply", "Multiply a by b.") {
    override fun apply(a: Float, b: Float): Float = a * b
}

private object DivideTool : BinaryFloatTool("divide", "Divide a by b.") {
    override fun apply(a: Float, b: Float): Float = a / b
}

private sealed interface Progress {
    data class Continue(
        val question: String,
        val responses: List<Message.Response>,
    ) : Progress

    data class Done(val answer: String) : Progress
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry.builder()
        .tool(PlusTool)
        .tool(MinusTool)
        .tool(MultiplyTool)
        .tool(DivideTool)
        .build()

    return AIAgent.builder()
        .promptExecutor(executor)
        .toolRegistry(toolRegistry)
        .graphStrategy("calculator") {
            withInput(String::class.java)
                .withOutput(String::class.java)
                .apply {
                    val request by node("calculator_request") { question: String ->
                        val prompt = buildPrompt(question)
                        Progress.Continue(question, requestMultiple(prompt))
                    }

                    val process by node("calculator_process") { step: Progress.Continue ->
                        val toolCalls = step.responses.filterIsInstance<Message.Tool.Call>()
                        if (toolCalls.isEmpty()) {
                            Progress.Done(extractAnswer(step.responses))
                        } else {
                            val toolResults = executeMultipleToolsCompat(toolCalls, true)
                            val followUpResponses = sendMultipleToolResultsCompat(toolResults)
                            if (followUpResponses.isEmpty()) {
                                Progress.Done(extractAnswer(step.responses))
                            } else {
                                Progress.Continue(
                                    question = step.question,
                                    responses = followUpResponses,
                                )
                            }
                        }
                    }

                    val finalize by node("calculator_finalize") { done: Progress.Done ->
                        done.answer
                    }

                    edge(nodeStart.forwardTo(request))
                    edge(request.forwardTo(process))
                    edge(process.forwardTo(process).onIsInstance(Progress.Continue::class))
                    edge(process.forwardTo(finalize).onIsInstance(Progress.Done::class))
                    edge(finalize.forwardTo(nodeFinish))
                }
                .build()
        }
        .install(installExtraFeatures)
        .build()
}

private fun buildPrompt(question: String): String = """
    You are a calculator agent.
    Solve the user's arithmetic question using the available tools:
    plus(a, b), minus(a, b), multiply(a, b), divide(a, b).

    Rules:
    - Use calculator tools instead of doing arithmetic directly in the final answer.
    - If multiple independent calculations are needed, call all needed tools in the same step.
    - If the calculation needs multiple dependent steps, use tools sequentially.
    - Return a concise natural language answer after all needed tool calls are complete.

    User question: $question
""".trimIndent()

private fun extractAnswer(responses: List<Message.Response>): String {
    val assistantTexts = responses
        .filterIsInstance<Message.Assistant>()
        .mapNotNull { it.content.trim().takeIf(String::isNotBlank) }

    if (assistantTexts.isNotEmpty()) {
        return assistantTexts.joinToString(" ")
    }

    return responses
        .mapNotNull { it.content.trim().takeIf(String::isNotBlank) }
        .lastOrNull()
        .orEmpty()
        .ifBlank { "I could not determine the answer." }
}

private suspend fun AIAgentGraphContextBase.requestMultiple(prompt: String): List<Message.Response> =
    invokeContextMethod("requestLLMMultiple", prompt) as List<Message.Response>

private suspend fun AIAgentGraphContextBase.executeMultipleToolsCompat(
    toolCalls: List<Message.Tool.Call>,
    parallel: Boolean,
): List<Any> = invokeContextMethod("executeMultipleTools", toolCalls, parallel) as List<Any>

private suspend fun AIAgentGraphContextBase.sendMultipleToolResultsCompat(
    toolResults: List<Any>,
): List<Message.Response> = invokeContextMethod("sendMultipleToolResults", toolResults) as List<Message.Response>

private fun AIAgentGraphContextBase.invokeContextMethod(name: String, vararg args: Any?): Any? {
    val method = javaClass.methods.firstOrNull { candidate ->
        candidate.name == name && candidate.parameterTypes.size == args.size
    } ?: error("Missing context method: $name(${args.size} args)")

    return method.invoke(this, *args)
}
