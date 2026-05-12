package koogbench.task12

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.singleRunStrategy
import ai.koog.agents.features.eventHandler.feature.handleEvents
import ai.koog.prompt.executor.clients.openrouter.OpenRouterModels
import ai.koog.prompt.executor.model.PromptExecutor
import io.opentelemetry.api.common.AttributeKey
import io.opentelemetry.api.common.Attributes
import io.opentelemetry.api.trace.Span
import io.opentelemetry.api.trace.SpanKind
import io.opentelemetry.api.trace.StatusCode
import io.opentelemetry.sdk.resources.Resource
import io.opentelemetry.sdk.trace.SdkTracerProvider
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor
import io.opentelemetry.sdk.trace.export.SpanExporter
import io.opentelemetry.context.Context
import java.util.concurrent.ConcurrentHashMap

private const val SERVICE_NAME = "koog-bench-observability"
private const val SERVICE_VERSION = "1.0.0"
private const val BENCHMARK_TASK = "12-opentelemetry-observability"

private data class RunTrace(
    val rootSpan: Span,
    val rootContext: Context,
    val llmSpan: Span? = null,
)

fun buildAgent(
    executor: PromptExecutor,
    spanExporter: SpanExporter,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val resourceAttributes = Attributes.builder()
        .put(AttributeKey.stringKey("service.name"), SERVICE_NAME)
        .put(AttributeKey.stringKey("service.version"), SERVICE_VERSION)
        .put(AttributeKey.stringKey("benchmark.task"), BENCHMARK_TASK)
        .build()

    val resource = Resource.create(resourceAttributes)

    val tracerProvider = SdkTracerProvider.builder()
        .setResource(resource)
        .addSpanProcessor(SimpleSpanProcessor.create(spanExporter))
        .build()

    val tracer = tracerProvider.get("koogbench.task12")
    val runs = ConcurrentHashMap<String, RunTrace>()

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenRouterModels.GPT4o,
        strategy = singleRunStrategy(),
        installFeatures = {
            handleEvents {
                onAgentStarting { ctx ->
                    val runId = ctx.runId.toString()
                    val rootSpan = tracer.spanBuilder("koog.agent.run")
                        .setSpanKind(SpanKind.INTERNAL)
                        .startSpan()
                    runs[runId] = RunTrace(
                        rootSpan = rootSpan,
                        rootContext = rootSpan.storeInContext(Context.root()),
                    )
                }

                onLLMCallStarting { ctx ->
                    val runId = ctx.runId.toString()
                    val parent = runs[runId] ?: return@onLLMCallStarting
                    val llmSpan = tracer.spanBuilder("koog.llm.call")
                        .setParent(parent.rootContext)
                        .setSpanKind(SpanKind.INTERNAL)
                        .startSpan()
                    runs[runId] = parent.copy(llmSpan = llmSpan)
                }

                onLLMCallCompleted { ctx ->
                    val runId = ctx.runId.toString()
                    val trace = runs[runId] ?: return@onLLMCallCompleted
                    trace.llmSpan?.apply {
                        setStatus(StatusCode.OK)
                        end()
                    }
                    runs[runId] = trace.copy(llmSpan = null)
                }

                onAgentCompleted { ctx ->
                    finishRun(runs, ctx.runId.toString(), null)
                }

                onAgentExecutionFailed { ctx ->
                    finishRun(runs, ctx.runId.toString(), ctx.error)
                }

                onAgentClosing {
                    tracerProvider.close()
                }
            }

            installExtraFeatures()
        },
    )
}

private fun finishRun(
    runs: ConcurrentHashMap<String, RunTrace>,
    runId: String,
    error: Throwable?,
) {
    val trace = runs.remove(runId) ?: return
    trace.llmSpan?.apply {
        if (error != null) {
            recordException(error)
            setStatus(StatusCode.ERROR)
        } else {
            setStatus(StatusCode.OK)
        }
        end()
    }
    trace.rootSpan.apply {
        if (error != null) {
            recordException(error)
            setStatus(StatusCode.ERROR)
        } else {
            setStatus(StatusCode.OK)
        }
        end()
    }
}
