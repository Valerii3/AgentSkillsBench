package koogbench.task12

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import io.opentelemetry.api.common.AttributeKey
import io.opentelemetry.api.common.Attributes
import io.opentelemetry.sdk.OpenTelemetrySdk
import io.opentelemetry.sdk.resources.Resource
import io.opentelemetry.sdk.trace.SdkTracerProvider
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor
import io.opentelemetry.sdk.trace.export.SpanExporter
import kotlin.coroutines.EmptyCoroutineContext

private const val SERVICE_NAME = "koog-bench-observability"
private const val SERVICE_VERSION = "1.0.0"
private const val BENCHMARK_TASK = "12-opentelemetry-observability"

fun buildAgent(
    executor: PromptExecutor,
    spanExporter: SpanExporter,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val telemetry = buildOpenTelemetry(spanExporter)
    val config = AIAgentConfig(
        prompt = prompt("task12") {
            system("You are a helpful assistant.")
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 1,
    )

    val featureInstaller: GraphAIAgent.FeatureContext.() -> Unit = {
        installOpenTelemetryFeature(
            featureContext = this,
            openTelemetry = telemetry,
            spanExporter = spanExporter,
        )
        installExtraFeatures()
    }

    return instantiateAgent(executor, config, featureInstaller)
}

private fun buildOpenTelemetry(spanExporter: SpanExporter): OpenTelemetrySdk {
    val resource = Resource.getDefault().merge(
        Resource.create(
            Attributes.builder()
                .put(AttributeKey.stringKey("service.name"), SERVICE_NAME)
                .put(AttributeKey.stringKey("service.version"), SERVICE_VERSION)
                .put(AttributeKey.stringKey("benchmark.task"), BENCHMARK_TASK)
                .build(),
        ),
    )

    val tracerProvider = SdkTracerProvider.builder()
        .setResource(resource)
        .addSpanProcessor(SimpleSpanProcessor.create(spanExporter))
        .build()

    return OpenTelemetrySdk.builder()
        .setTracerProvider(tracerProvider)
        .build()
}

@Suppress("UNCHECKED_CAST")
private fun instantiateAgent(
    executor: PromptExecutor,
    config: AIAgentConfig,
    featureInstaller: GraphAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String> {
    val ctorResult = GraphAIAgent::class.java.constructors
        .asSequence()
        .filterNot { it.isSynthetic }
        .sortedBy { it.parameterCount }
        .firstNotNullOfOrNull { constructor ->
            buildArguments(constructor.parameterTypes, executor, config, featureInstaller)?.let { args ->
                runCatching { constructor.newInstance(*args) as AIAgent<String, String> }.getOrNull()
            }
        }
    if (ctorResult != null) {
        return ctorResult
    }

    val factoryCandidates = buildList {
        addAll(GraphAIAgent::class.java.methods.asIterable())
        GraphAIAgent::class.java.declaredFields
            .firstOrNull { it.name == "Companion" }
            ?.let { field ->
                runCatching {
                    field.isAccessible = true
                    field.get(null)
                }.getOrNull()
            }
            ?.let { companion ->
                addAll(companion.javaClass.methods.asIterable())
            }
    }

    val factoryResult = factoryCandidates
        .asSequence()
        .filter { method ->
            AIAgent::class.java.isAssignableFrom(method.returnType) ||
                GraphAIAgent::class.java.isAssignableFrom(method.returnType)
        }
        .filterNot { it.isSynthetic }
        .sortedBy { it.parameterCount }
        .firstNotNullOfOrNull { method ->
            val receiver =
                if (method.declaringClass == GraphAIAgent::class.java) {
                    null
                } else {
                    runCatching {
                        method.declaringClass.getDeclaredField("INSTANCE").apply {
                            isAccessible = true
                        }.get(null)
                    }.getOrNull()
                }

            buildArguments(method.parameterTypes, executor, config, featureInstaller)?.let { args ->
                runCatching { method.invoke(receiver, *args) as AIAgent<String, String> }.getOrNull()
            }
        }

    return requireNotNull(factoryResult) {
        "Unable to construct GraphAIAgent for task 12 with the available Koog API."
    }
}

private fun buildArguments(
    parameterTypes: Array<Class<*>>,
    executor: PromptExecutor,
    config: AIAgentConfig,
    featureInstaller: GraphAIAgent.FeatureContext.() -> Unit,
): Array<Any?>? {
    val args = arrayOfNulls<Any?>(parameterTypes.size)
    var usedExecutor = false
    var usedConfig = false
    var usedFeatureInstaller = false

    parameterTypes.forEachIndexed { index, parameterType ->
        val argument = when {
            parameterType.isAssignableFrom(executor.javaClass) -> {
                usedExecutor = true
                executor
            }

            parameterType.isAssignableFrom(AIAgentConfig::class.java) -> {
                usedConfig = true
                config
            }

            parameterType.name == "kotlin.jvm.functions.Function1" -> {
                usedFeatureInstaller = true
                featureInstaller
            }

            parameterType == java.lang.Integer.TYPE || parameterType == Integer::class.java -> 1
            parameterType == java.lang.Long.TYPE || parameterType == java.lang.Long::class.java -> 1L
            parameterType == java.lang.Boolean.TYPE || parameterType == java.lang.Boolean::class.java -> false
            parameterType == String::class.java || parameterType == CharSequence::class.java -> "task12"
            parameterType.name == "kotlin.coroutines.CoroutineContext" -> EmptyCoroutineContext
            parameterType.isPrimitive -> return null
            else -> null
        }
        args[index] = argument
    }

    return if (usedExecutor && usedConfig && usedFeatureInstaller) args else null
}

private fun installOpenTelemetryFeature(
    featureContext: GraphAIAgent.FeatureContext,
    openTelemetry: OpenTelemetrySdk,
    spanExporter: SpanExporter,
) {
    val feature = loadFeatureSingleton(
        "ai.koog.agents.features.opentelemetry.feature.OpenTelemetry",
        "ai.koog.agents.features.openTelemetry.feature.OpenTelemetry",
        "ai.koog.agents.features.opentelemetry.feature.OpenTelemetryFeature",
        "ai.koog.agents.features.openTelemetry.feature.OpenTelemetryFeature",
    ) ?: throw IllegalStateException("Koog OpenTelemetry feature class not found.")

    val installMethod = featureContext.javaClass.methods
        .filter { it.name == "install" }
        .sortedBy { it.parameterCount }
        .firstOrNull { method ->
            method.parameterTypes.isNotEmpty() &&
                method.parameterTypes.first().isAssignableFrom(feature.javaClass)
        }
        ?: throw IllegalStateException("GraphAIAgent feature install method not found.")

    when (installMethod.parameterCount) {
        1 -> {
            configureOpenTelemetryConfig(
                config = feature,
                openTelemetry = openTelemetry,
                tracerProvider = openTelemetry.sdkTracerProvider,
                resource = openTelemetry.sdkTracerProvider.resource,
                spanExporter = spanExporter,
            )
            installMethod.invoke(featureContext, feature)
        }
        2 -> installMethod.invoke(
            featureContext,
            feature,
            { cfg: Any? ->
                cfg?.let {
                    configureOpenTelemetryConfig(
                        config = it,
                        openTelemetry = openTelemetry,
                        tracerProvider = openTelemetry.sdkTracerProvider,
                        resource = openTelemetry.sdkTracerProvider.resource,
                        spanExporter = spanExporter,
                    )
                }
            },
        )

        else -> throw IllegalStateException(
            "Unsupported OpenTelemetry install signature with ${installMethod.parameterCount} parameters.",
        )
    }
}

private fun loadFeatureSingleton(vararg classNames: String): Any? {
    for (className in classNames) {
        val klass = runCatching { Class.forName(className) }.getOrNull() ?: continue

        runCatching {
            klass.getDeclaredField("INSTANCE").apply { isAccessible = true }.get(null)
        }.getOrNull()?.let { return it }

        runCatching {
            klass.getDeclaredConstructor().apply { isAccessible = true }.newInstance()
        }.getOrNull()?.let { return it }
    }

    return null
}

private fun configureOpenTelemetryConfig(
    config: Any,
    openTelemetry: OpenTelemetrySdk,
    tracerProvider: SdkTracerProvider,
    resource: Resource,
    spanExporter: SpanExporter,
) {
    val valuesByType = linkedMapOf<Class<*>, Any>(
        OpenTelemetrySdk::class.java to openTelemetry,
        tracerProvider.javaClass to tracerProvider,
        Resource::class.java to resource,
        SpanExporter::class.java to spanExporter,
        String::class.java to SERVICE_NAME,
    )
    val methods = config.javaClass.methods.filter { it.parameterCount == 1 }

    methods.forEach { method ->
        val parameterType = method.parameterTypes.single()
        val value = when {
            parameterType.isAssignableFrom(OpenTelemetrySdk::class.java) -> openTelemetry
            parameterType.isAssignableFrom(tracerProvider.javaClass) -> tracerProvider
            parameterType.isAssignableFrom(Resource::class.java) -> resource
            parameterType.isAssignableFrom(SpanExporter::class.java) -> spanExporter
            parameterType == String::class.java -> stringValueForMethod(method.name)
            else -> valuesByType.entries.firstOrNull { (type, _) -> parameterType.isAssignableFrom(type) }?.value
        } ?: return@forEach

        runCatching { method.invoke(config, value) }
    }

    config.javaClass.declaredFields.forEach { field ->
        val value = when {
            field.type.isAssignableFrom(OpenTelemetrySdk::class.java) -> openTelemetry
            field.type.isAssignableFrom(tracerProvider.javaClass) -> tracerProvider
            field.type.isAssignableFrom(Resource::class.java) -> resource
            field.type.isAssignableFrom(SpanExporter::class.java) -> spanExporter
            field.type == String::class.java -> stringValueForMethod(field.name)
            else -> null
        } ?: return@forEach

        runCatching {
            field.isAccessible = true
            field.set(config, value)
        }
    }
}

private fun stringValueForMethod(name: String): String? {
    val normalized = name.lowercase()
    return when {
        "servicename" in normalized -> SERVICE_NAME
        "serviceversion" in normalized || normalized.endsWith("version") -> SERVICE_VERSION
        "benchmarktask" in normalized || normalized.endsWith("task") -> BENCHMARK_TASK
        else -> null
    }
}
