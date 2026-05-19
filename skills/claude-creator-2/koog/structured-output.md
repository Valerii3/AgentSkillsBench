# Structured output (deep dive)

Use this when the simple `executeStructured<T>(prompt, model, examples, fixingParser)` pattern in SKILL.md isn't enough — typically when you need provider-specific schemas, polymorphic responses, or manual schema control.

## Data class checklist

- `@Serializable` on every class involved (kotlinx.serialization).
- `@SerialName("...")` to fix the name the LLM sees.
- `@LLMDescription("...")` at class level.
- `@property:LLMDescription("...")` on **every** field — this is the single biggest accuracy lever.

## Supported features

- Nested classes — any depth.
- Collections: `List<T>`, `Map<K, V>`.
- Enums.
- Polymorphism via `sealed class` with `@SerialName` on each subtype. Note: LLMs are noticeably weaker with sealed hierarchies; consider flattening when possible.

Example sealed hierarchy:

```kotlin
@Serializable
@SerialName("WeatherAlert")
sealed class WeatherAlert {
    abstract val severity: Severity
    abstract val message: String

    @Serializable
    @SerialName("Severity")
    enum class Severity { Low, Moderate, Severe, Extreme }

    @Serializable
    @SerialName("StormAlert")
    data class StormAlert(
        override val severity: Severity,
        override val message: String,
        @property:LLMDescription("Wind speed in km/h") val windSpeed: Double
    ) : WeatherAlert()

    @Serializable
    @SerialName("FloodAlert")
    data class FloodAlert(
        override val severity: Severity,
        override val message: String,
        @property:LLMDescription("Expected rainfall in mm") val expectedRainfall: Double
    ) : WeatherAlert()
}
```

## The three layers (signatures)

| Layer | Method | Returns |
|---|---|---|
| Prompt executor | `executor.executeStructured<T>(prompt, model, examples?, fixingParser?)` | `Result<StructuredResponse<T>>` |
| Agent session | `llm.writeSession { requestLLMStructured<T>(examples?, fixingParser?) }` | `Result<StructuredResponse<T>>` |
| Graph node | `nodeLLMRequestStructured<T>(name?, examples?, fixingParser?)` | node delegate producing `Result<StructuredResponse<T>>` |

`StructureFixingParser(model = ..., retries = 3, prompt = ...?)` retries with an auxiliary LLM when JSON parsing fails. Default retries = 3.

## Examples speed up convergence

```kotlin
val exampleForecasts = listOf(
    SimpleWeatherForecast(location = "New York", temperature = 25, conditions = "Sunny"),
    SimpleWeatherForecast(location = "London",   temperature = 18, conditions = "Cloudy")
)
```

Provided examples are injected as additional context for the LLM to learn the shape.

## Advanced: manual schema + provider-specific config

Use this when:

- Different providers need different schema dialects.
- You want to choose `Native` vs `Manual` (prompting-based) structured output explicitly.
- You need to fall back when a provider isn't configured.

```kotlin
val genericStructure   = JsonStructure.create<WeatherForecast>(StandardJsonSchemaGenerator, exampleForecasts)
val openAiStructure    = JsonStructure.create<WeatherForecast>(OpenAIBasicJsonSchemaGenerator, exampleForecasts)
val anthropicStructure = JsonStructure.create<WeatherForecast>(AnthropicBasicJsonSchemaGenerator, exampleForecasts)

val response = promptExecutor.executeStructured(
    prompt = prompt("structured-data") {
        system("You are a weather forecasting assistant.")
        user("What is the weather forecast for Amsterdam?")
    },
    model = OpenAIModels.Chat.GPT4oMini,
    config = StructuredRequestConfig(
        byProvider = mapOf(
            LLMProvider.OpenAI    to StructuredRequest.Native(openAiStructure),
            LLMProvider.Anthropic to StructuredRequest.Native(anthropicStructure)
        ),
        default = StructuredRequest.Manual(genericStructure)
    ),
    fixingParser = StructureFixingParser(AnthropicModels.Haiku_4_5, retries = 2)
)
```

## Schema generators

| Generator | Use when |
|---|---|
| `StandardJsonSchemaGenerator` | Full JSON Schema with polymorphism, `$defs`, recursive refs. |
| `BasicJsonSchemaGenerator` | Simplified schema (no polymorphism); broader model compatibility. |
| `OpenAIBasicJsonSchemaGenerator`, `AnthropicBasicJsonSchemaGenerator`, `GoogleBasicJsonSchemaGenerator`, etc. | Provider-optimized schemas. |

## Two structured-output modes

- `StructuredRequest.Native(schema)` — use the provider's native structured-output capability (OpenAI `response_format`, Anthropic tool-use, etc.). Highest fidelity when supported.
- `StructuredRequest.Manual(schema)` — inject schema into the prompt as text and parse the JSON response. Universal fallback.

`executeStructured` (simple form) auto-selects the best mode based on the model's capabilities — that's the default and usually correct.

## When to use which form

Start with the simple form. Switch to the advanced form only if you observe:

- The same data shape needs to differ across providers (e.g. OpenAI accepts certain `$ref` patterns Anthropic doesn't).
- You want to force `Manual` mode (e.g. to control the exact prompt wording).
- You're authoring a library and need predictable behavior across many models.

Source: https://docs.koog.ai/structured-output/
