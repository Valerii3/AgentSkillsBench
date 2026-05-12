package koogbench.task12

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.singleRunStrategy
import ai.koog.agents.core.feature.*
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import io.opentelemetry.api.common.AttributeKey
import io.opentelemetry.api.common.Attributes
import io.opentelemetry.api.trace.Span
import io.opentelemetry.api.trace.SpanKind
import io.opentelemetry.context.Context
import io.opentelemetry.sdk.OpenTelemetrySdk
import io.opentelemetry.sdk.resources.Resource
import io.opentelemetry.sdk.trace.SdkTracerProvider
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor
import io.opentelemetry.sdk.trace.export.SpanExporter

private const val SERVICE_NAME = "koog-bench-observability"
private const val SERVICE_VERSION = "1.0.0"
private const val BENCHMARK_TASK = "12-opentelemetry-observability"

fun buildAgent(
    executor: PromptExecutor,
    spanExporter: SpanExporter,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4o,
        strategy = singleRunStrategy(),
        systemPrompt = null,
    ) {
        install(ObservabilityFeature) {
            exporter = spanExporter
        }

        installExtraFeatures()
    }
}

private class ObservabilityFeature private constructor(
    private val tracerProvider: SdkTracerProvider,
    private val tracer: io.opentelemetry.api.trace.Tracer,
) {
    private val activeSpans = ArrayDeque<Span>()

    private fun startSpan(name: String, kind: SpanKind = SpanKind.INTERNAL): Span {
        val parent = peekSpan()
        val builder = tracer.spanBuilder(name).setSpanKind(kind)
        if (parent != null) {
            builder.setParent(Context.root().with(parent))
        }
        val span = builder.startSpan()
        pushSpan(span)
        return span
    }

    private fun finishSpan() {
        val span = popSpan() ?: return
        span.end()
    }

    private fun finishAll() {
        while (true) {
            val span = popSpan() ?: break
            span.end()
        }
    }

    private fun pushSpan(span: Span) {
        synchronized(activeSpans) {
            activeSpans.addLast(span)
        }
    }

    private fun peekSpan(): Span? {
        synchronized(activeSpans) {
            return activeSpans.lastOrNull()
        }
    }

    private fun popSpan(): Span? {
        synchronized(activeSpans) {
            return activeSpans.removeLastOrNull()
        }
    }

    private fun shutdown() {
        tracerProvider.shutdown().join(5_000, java.util.concurrent.TimeUnit.MILLISECONDS)
    }

    class Config {
        lateinit var exporter: SpanExporter
    }

    companion object Feature : AIAgentFeature<Config, ObservabilityFeature> {
        override val key = createStorageKey<ObservabilityFeature>("task12-opentelemetry-observability")

        override fun createInitialConfig(): Config = Config()

        override fun install(config: Config, pipeline: AIAgentPipeline) {
            val resource = Resource.create(
                Attributes.of(
                    AttributeKey.stringKey("service.name"), SERVICE_NAME,
                    AttributeKey.stringKey("service.version"), SERVICE_VERSION,
                    AttributeKey.stringKey("benchmark.task"), BENCHMARK_TASK,
                ),
            )

            val tracerProvider = SdkTracerProvider.builder()
                .setResource(resource)
                .addSpanProcessor(SimpleSpanProcessor.create(config.exporter))
                .build()

            val feature = ObservabilityFeature(
                tracerProvider = tracerProvider,
                tracer = OpenTelemetrySdk.builder()
                    .setTracerProvider(tracerProvider)
                    .build()
                    .getTracer("koogbench.task12", SERVICE_VERSION),
            )
            val ctx = InterceptContext(this, feature)

            pipeline.interceptAgentStarting(ctx) { event ->
                feature.startSpan("agent", SpanKind.INTERNAL)
            }
            pipeline.interceptStrategyStarting(ctx) { event ->
                feature.startSpan("strategy:${event.strategy.name}", SpanKind.INTERNAL)
            }
            pipeline.interceptNodeExecutionStarting(ctx) { event ->
                feature.startSpan("node:${event.node.name}", SpanKind.INTERNAL)
            }
            pipeline.interceptLLMCallStarting(ctx) { event ->
                feature.startSpan("llm-call", SpanKind.CLIENT)
            }
            pipeline.interceptToolCallStarting(ctx) { event ->
                feature.startSpan("tool:${event.toolName}", SpanKind.INTERNAL)
            }

            pipeline.interceptToolCallCompleted(ctx) { event ->
                feature.finishSpan()
            }
            pipeline.interceptLLMCallCompleted(ctx) { event ->
                feature.finishSpan()
            }
            pipeline.interceptNodeExecutionCompleted(ctx) { event ->
                feature.finishSpan()
            }
            pipeline.interceptStrategyCompleted(ctx) { event ->
                feature.finishSpan()
            }
            pipeline.interceptAgentCompleted(ctx) { event ->
                feature.finishSpan()
            }
            pipeline.interceptAgentClosing(ctx) { event ->
                feature.finishAll()
                feature.shutdown()
            }
        }
    }
}
