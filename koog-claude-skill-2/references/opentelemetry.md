# OpenTelemetry

Use OpenTelemetry for production observability — spans, traces, and metrics exported to a backend.

```kotlin
import ai.koog.agents.features.opentelemetry.feature.OpenTelemetry

val agent = AIAgent(
    promptExecutor = executor,
    llmModel = model,
    systemPrompt = "...",
    toolRegistry = toolRegistry,
) {
    install(OpenTelemetry) {
        // configure exporters (OTLP, Jaeger, Zipkin, etc.)
    }
}
```

## Guidance

- Prefer OpenTelemetry over Tracing for production monitoring.
- Configure an OTLP exporter that matches your platform (Grafana, Honeycomb, Datadog, etc.).
- Sample at the agent level when traffic is high.
- Keep API keys in environment variables or a secret manager.
