package koogbench.task12

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.features.eventHandler.feature.handleEvents
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import io.opentelemetry.api.trace.Span
import io.opentelemetry.context.Context
import io.opentelemetry.sdk.resources.Resource
import io.opentelemetry.sdk.trace.SdkTracerProvider
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor
import io.opentelemetry.sdk.trace.export.SpanExporter
import io.opentelemetry.api.common.Attributes
import java.util.concurrent.atomic.AtomicReference

private const val SERVICE_NAME = "koog-bench-observability"
private const val SERVICE_VERSION = "1.0.0"
private const val BENCHMARK_TASK = "12-opentelemetry-observability"

fun buildAgent(
    executor: PromptExecutor,
    spanExporter: SpanExporter,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val tracerProvider = SdkTracerProvider.builder()
        .setResource(
            Resource.getDefault().merge(
                Resource.create(
                    Attributes.builder()
                        .put("service.name", SERVICE_NAME)
                        .put("service.version", SERVICE_VERSION)
                        .put("benchmark.task", BENCHMARK_TASK)
                        .build()
                )
            )
        )
        .addSpanProcessor(SimpleSpanProcessor.create(spanExporter))
        .build()

    val tracer = tracerProvider.get("koogbench.task12")
    val runSpanRef = AtomicReference<Span?>()
    val llmSpanRef = AtomicReference<Span?>()

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = "You are a helpful assistant."
    ) {
        handleEvents {
            onAgentStarting { ctx ->
                runSpanRef.getAndSet(
                    tracer.spanBuilder("koog.agent.run")
                        .setAttribute("koog.run_id", ctx.runId.toString())
                        .startSpan()
                )?.end()
            }

            onLLMCallStarting { ctx ->
                val builder = tracer.spanBuilder("koog.llm.call")
                runSpanRef.get()?.let { parent ->
                    builder.setParent(Context.current().with(parent))
                }

                llmSpanRef.getAndSet(
                    builder
                        .setAttribute("llm.tools.count", ctx.tools.size.toLong())
                        .startSpan()
                )?.end()
            }

            onLLMCallCompleted { ctx ->
                llmSpanRef.getAndSet(null)?.apply {
                    setAttribute("llm.responses.count", ctx.responses.size.toLong())
                    end()
                }
            }

            onAgentCompleted { ctx ->
                llmSpanRef.getAndSet(null)?.end()
                runSpanRef.getAndSet(null)?.apply {
                    setAttribute("agent.result.length", ctx.result.toString().length.toLong())
                    end()
                }
                tracerProvider.forceFlush()
            }

            onAgentClosing {
                llmSpanRef.getAndSet(null)?.end()
                runSpanRef.getAndSet(null)?.end()
                tracerProvider.forceFlush()
                tracerProvider.shutdown()
            }
        }

        installExtraFeatures()
    }
}
