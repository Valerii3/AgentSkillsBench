package koogbench.task10

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLModel
import io.mockk.mockk

private const val TOOL_TRANSFER = "transferMoney"
private const val TOOL_ANALYTICS = "analyzeTransactions"

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val transferAgent = buildSpecializedAgent(
        executor = executor,
        promptName = "task10-transfer",
        systemPrompt = """
            You are a banking assistant specialized in money transfers.
            Handle transfer-related requests briefly and clearly.
        """.trimIndent(),
    )

    val analyticsAgent = buildSpecializedAgent(
        executor = executor,
        promptName = "task10-analytics",
        systemPrompt = """
            You are a banking assistant specialized in transaction analysis.
            Handle analytics-related requests briefly and clearly.
        """.trimIndent(),
    )

    val routerConfig = agentConfig(
        promptName = "task10-router",
        systemPrompt = """
            You are a banking router.
            Decide whether the request is about transferring money or analyzing transactions.
            If it is about transferring money, call the tool named $TOOL_TRANSFER.
            If it is about transaction analysis, call the tool named $TOOL_ANALYTICS.
            After using the correct tool, answer in a short natural language sentence.
        """.trimIndent(),
    )

    return newGraphAgent(
        executor = executor,
        config = routerConfig,
        featureContext = {
            installExtraFeatures()
            registerTool(createAgentToolFor(transferAgent, TOOL_TRANSFER))
            registerTool(createAgentToolFor(analyticsAgent, TOOL_ANALYTICS))
        },
    )
}

private fun buildSpecializedAgent(
    executor: PromptExecutor,
    promptName: String,
    systemPrompt: String,
): AIAgent<String, String> = newGraphAgent(
    executor = executor,
    config = agentConfig(promptName, systemPrompt),
)

private fun agentConfig(promptName: String, systemPrompt: String): AIAgentConfig =
    AIAgentConfig(
        prompt = prompt(promptName) {
            system(systemPrompt)
        },
        model = mockk<LLModel>(relaxed = true),
        maxAgentIterations = 8,
    )

@Suppress("UNCHECKED_CAST")
private fun newGraphAgent(
    executor: PromptExecutor,
    config: AIAgentConfig,
    featureContext: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val graphAgentClass = GraphAIAgent::class.java
    val constructors = graphAgentClass.constructors.sortedWith(
        compareByDescending<java.lang.reflect.Constructor<*>> { it.parameterCount }
            .thenBy { it.parameterTypes.joinToString(separator = ",") { type -> type.name } },
    )

    for (constructor in constructors) {
        val args = buildConstructorArgs(
            parameterTypes = constructor.parameterTypes,
            executor = executor,
            config = config,
            prompt = config.prompt,
            featureContext = featureContext,
        )
            ?: continue
        try {
            return constructor.newInstance(*args) as AIAgent<String, String>
        } catch (_: Throwable) {
            // Try the next constructor shape.
        }
    }

    error("Unable to instantiate GraphAIAgent with the available constructors.")
}

private fun buildConstructorArgs(
    parameterTypes: Array<Class<*>>,
    executor: PromptExecutor,
    config: AIAgentConfig,
    prompt: Any,
    featureContext: GraphAIAgent.FeatureContext.() -> Unit,
): Array<Any?>? {
    val args = arrayOfNulls<Any?>(parameterTypes.size)

    for ((index, type) in parameterTypes.withIndex()) {
        args[index] = when {
            type.isAssignableFrom(executor.javaClass) || type.name == PromptExecutor::class.java.name ->
                executor

            type.isAssignableFrom(config.javaClass) || type.name == AIAgentConfig::class.java.name ->
                config

            type.name.contains("Prompt") && type.isAssignableFrom(prompt.javaClass) ->
                prompt

            type.name == "java.lang.String" || type == String::class.java ->
                "task10-agent"

            type.name.startsWith("kotlin.jvm.functions.Function") ||
                type.name.endsWith("FeatureContext;") ||
                type.name.contains("FeatureContext") ->
                featureContext

            type == java.lang.Integer.TYPE || type == Int::class.javaObjectType ->
                8

            type == java.lang.Boolean.TYPE || type == Boolean::class.javaObjectType ->
                false

            else -> return null
        }
    }

    return args
}

private fun createAgentToolFor(agent: AIAgent<String, String>, toolName: String): Any {
    val methods = agent.javaClass.methods
        .filter { it.name == "createAgentTool" }
        .sortedWith(compareBy<java.lang.reflect.Method> { it.parameterCount }.thenBy { it.parameterTypes.joinToString { type -> type.name } })

    for (method in methods) {
        val args = arrayOfNulls<Any?>(method.parameterCount)
        for ((index, type) in method.parameterTypes.withIndex()) {
            args[index] = when {
                type.isAssignableFrom(agent.javaClass) ->
                    agent

                type.name == "java.lang.String" || type == String::class.java || type == CharSequence::class.java ->
                    toolName

                type.name.startsWith("kotlin.jvm.functions.Function") ->
                    null

                else ->
                    null
            }
        }

        if (args.any { it == null }) {
            // Only attempt overloads we can populate with the available values.
            continue
        }

        try {
            return method.invoke(agent, *args)
        } catch (_: Throwable) {
            // Try the next overload.
        }
    }

    error("Unable to create agent tool '$toolName'.")
}

private fun registerTool(context: Any, tool: Any) {
    val candidateMethods = context.javaClass.methods.filter { method ->
        method.parameterCount == 1 &&
            (method.name == "tool" ||
                method.name == "addTool" ||
                method.name == "registerTool" ||
                method.name == "add") &&
            method.parameterTypes[0].isAssignableFrom(tool.javaClass)
    }

    for (method in candidateMethods) {
        try {
            method.invoke(context, tool)
            return
        } catch (_: Throwable) {
            // Try the next registration path.
        }
    }

    val pluralMethods = context.javaClass.methods.filter { method ->
        method.parameterCount == 1 &&
            (method.name == "tools" || method.name == "registerTools")
    }

    for (method in pluralMethods) {
        for (value in arrayOf(listOf(tool), setOf(tool), arrayOf(tool))) {
            try {
                method.invoke(context, value)
                return
            } catch (_: Throwable) {
                // Try the next registration path.
            }
        }
    }

    error("Unable to register tool '${tool.javaClass.name}' on ${context.javaClass.name}.")
}
