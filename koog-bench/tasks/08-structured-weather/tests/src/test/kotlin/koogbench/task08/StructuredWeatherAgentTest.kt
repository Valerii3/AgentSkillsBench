package koogbench.task08

import ai.koog.agents.testing.feature.withTesting
import ai.koog.agents.testing.tools.getMockExecutor
import ai.koog.agents.features.eventHandler.feature.EventHandler
import koogbench.TraceRecorder
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class StructuredWeatherAgentTest {

    private val newYorkJson = """
        {
          "type": "WeatherForecast",
          "temperature": 22,
          "conditions": "sunny",
          "precipitation": 10,
          "latLon": { "type": "LatLon", "lat": 40.71, "lon": -74.01 },
          "pollution": "Low"
        }
    """.trimIndent()

    @Test
    fun `typed_forecast returns parsed WeatherForecast`() = runTest {
        val recorder = TraceRecorder()
        val mock = getMockExecutor {
            mockLLMAnswer(newYorkJson).asDefaultResponse
        }
        val agent = buildAgent(mock) {
            withTesting()
            install(EventHandler, recorder.eventHandlerConfig)
        }
        val forecast = agent.run(WeatherForecastRequest("New York", "USA"))
        assertNotNull(forecast)
        assertEquals(22, forecast.temperature)
        assertEquals(40.71, forecast.latLon.lat, "lat")
        assertEquals(-74.01, forecast.latLon.lon, "lon")
    }

    @Test
    fun `pollution enum is Low`() = runTest {
        val mock = getMockExecutor { mockLLMAnswer(newYorkJson).asDefaultResponse }
        val agent = buildAgent(mock)
        val forecast = agent.run(WeatherForecastRequest("New York", "USA"))
        assertEquals(WeatherForecast.Pollution.Low, forecast.pollution)
    }
}
