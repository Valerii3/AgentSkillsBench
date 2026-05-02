package koogbench.task14

import ai.koog.agents.core.tools.SimpleTool
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.features.eventHandler.feature.EventHandler
import ai.koog.agents.testing.feature.withTesting
import ai.koog.agents.testing.tools.getMockExecutor
import koogbench.TraceRecorder
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.Serializable
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlin.io.path.absolutePathString
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertTrue

class McpLocalToolAgentTest {

    @Test
    fun `calls_mcp_tool through stdio registry`() = runTest {
        withMcpStdioServer { stdioProcess ->
            val recorder = TraceRecorder()
            val mock = getMockExecutor {
                mockLLMToolCall(LookupAccountTool, LookupAccountTool.Args("acct-123")) onRequestContains "acct-123"
                mockLLMAnswer("Account acct-123 is ACTIVE.") onRequestContains "ACTIVE"
            }
            val agent = buildAgent(mock, stdioProcess) {
                withTesting()
                install(EventHandler, recorder.eventHandlerConfig)
            }

            agent.run("Check account acct-123")

            assertTrue(
                recorder.called("lookup_account"),
                "expected MCP lookup_account call; got ${recorder.toolNames()}",
            )
        }
    }

    @Test
    fun `returns_account_status from MCP tool result`() = runTest {
        withMcpStdioServer { stdioProcess ->
            val mock = getMockExecutor {
                mockLLMToolCall(LookupAccountTool, LookupAccountTool.Args("acct-456")) onRequestContains "acct-456"
                mockLLMAnswer("Account acct-456 is ACTIVE with no holds.") onRequestContains "ACTIVE"
            }
            val agent = buildAgent(mock, stdioProcess)

            val result = agent.run("What is the status of account acct-456?")

            assertContains(result, "acct-456")
            assertContains(result, "ACTIVE")
        }
    }

    private suspend fun withMcpStdioServer(block: suspend (Process) -> Unit) {
        // The Python MCP server is shipped as a test resource. Copy it to a temp file
        // so ProcessBuilder can run it from the filesystem (resources may live inside a JAR
        // in some build configurations).
        val resource = checkNotNull(javaClass.classLoader.getResource("mcp_stdio_server.py")) {
            "mcp_stdio_server.py not found on test classpath"
        }
        val temp = Files.createTempFile("mcp_stdio_server", ".py")
        resource.openStream().use { input ->
            Files.copy(input, temp, StandardCopyOption.REPLACE_EXISTING)
        }
        temp.toFile().setExecutable(true)

        val process = ProcessBuilder("python3", temp.absolutePathString())
            .redirectErrorStream(false)
            .start()

        try {
            block(process)
        } finally {
            process.destroyForcibly()
            Files.deleteIfExists(temp)
        }
    }
}

internal object LookupAccountTool : SimpleTool<LookupAccountTool.Args>(
    argsSerializer = Args.serializer(),
    name = "lookup_account",
    description = "Lookup account status by account id",
) {
    @Serializable
    data class Args(@property:LLMDescription("Account id") val account_id: String)
    override suspend fun execute(args: Args): String = "Account ${args.account_id} is ACTIVE"
}
