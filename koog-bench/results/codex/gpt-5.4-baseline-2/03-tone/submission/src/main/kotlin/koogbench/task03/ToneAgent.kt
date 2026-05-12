package koogbench.task03

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.executor.model.PromptExecutor
import java.lang.reflect.Constructor
import java.lang.reflect.Method

fun positive_tone_analyzer(text: String): String = "The text has a positive tone."

fun negative_tone_analyzer(text: String): String = "The text has a negative tone."

fun neutral_tone_analyzer(text: String): String = "The text has a neutral tone."

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> =
    createGraphAgent(executor, installExtraFeatures)

@Suppress("UNCHECKED_CAST")
private fun createGraphAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String> {
    val featureBlock: GraphAIAgent.FeatureContext.() -> Unit = {
        installToneTools()
        installExtraFeatures()
    }
    val agentClass = GraphAIAgent::class.java
    val constructors = agentClass.constructors + agentClass.declaredConstructors

    for (constructor in constructors) {
        runCatching {
            return constructor.newGraphAgentInstance(executor, featureBlock) as AIAgent<String, String>
        }
    }

    val factoryMethods = agentClass.methods + agentClass.declaredMethods
    for (method in factoryMethods) {
        if (!java.lang.reflect.Modifier.isStatic(method.modifiers)) continue
        runCatching {
            return method.newGraphAgentInstance(executor, featureBlock) as AIAgent<String, String>
        }
    }

    error("Unable to construct GraphAIAgent using the available Koog APIs.")
}

private fun Constructor<*>.newGraphAgentInstance(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
): Any {
    val args = buildGraphAgentArguments(parameterTypes, executor, installExtraFeatures)
    isAccessible = true
    return newInstance(*args)
}

private fun Method.newGraphAgentInstance(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
): Any {
    val args = buildGraphAgentArguments(parameterTypes, executor, installExtraFeatures)
    isAccessible = true
    return invoke(null, *args)
}

private fun buildGraphAgentArguments(
    parameterTypes: Array<Class<*>>,
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
): Array<Any?> {
    val values = ArrayList<Any?>(parameterTypes.size)
    for (parameterType in parameterTypes) {
        values += when {
            parameterType.isAssignableFrom(executor.javaClass) || parameterType.isInstance(executor) -> executor
            parameterType.name.contains("Function") ||
                parameterType.name.contains("kotlin.jvm.functions") ||
                parameterType.name.contains("Function1") -> installExtraFeatures
            parameterType == java.lang.Object::class.java -> {
                if (values.any { it === executor }) installExtraFeatures else executor
            }
            parameterType.isPrimitive -> return emptyArray()
            else -> null
        }
    }
    return values.toTypedArray()
}

private fun GraphAIAgent.FeatureContext.tool(
    name: String,
    implementation: (String) -> String,
) {
    val contextClass = this.javaClass
    val candidates = contextClass.methods + contextClass.declaredMethods
    val functionValue: Any = implementation

    for (candidate in candidates) {
        if (!candidate.name.equals("tool", ignoreCase = true) &&
            !candidate.name.equals("registerTool", ignoreCase = true) &&
            !candidate.name.equals("addTool", ignoreCase = true) &&
            !candidate.name.equals("installTool", ignoreCase = true)
        ) {
            continue
        }

        val params = candidate.parameterTypes
        runCatching {
            when (params.size) {
                1 -> {
                    if (params[0].isAssignableFrom(functionValue.javaClass) || params[0].name.contains("Function")) {
                        candidate.isAccessible = true
                        candidate.invoke(this, functionValue)
                        return
                    }
                }

                2 -> {
                    if ((params[0] == String::class.java || params[0].isAssignableFrom(String::class.java)) &&
                        (params[1].isAssignableFrom(functionValue.javaClass) || params[1].name.contains("Function"))
                    ) {
                        candidate.isAccessible = true
                        candidate.invoke(this, name, functionValue)
                        return
                    }
                }
            }
        }
    }

    error("Unable to register tool '$name' on ${contextClass.name}.")
}

private fun GraphAIAgent.FeatureContext.installToneTools() {
    tool("positive_tone_analyzer", ::positive_tone_analyzer)
    tool("negative_tone_analyzer", ::negative_tone_analyzer)
    tool("neutral_tone_analyzer", ::neutral_tone_analyzer)
}
