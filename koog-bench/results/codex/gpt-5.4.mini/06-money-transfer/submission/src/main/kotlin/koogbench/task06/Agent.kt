package koogbench.task06

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.nodeExecuteMultipleTools
import ai.koog.agents.core.dsl.extension.nodeLLMRequestMultiple
import ai.koog.agents.core.dsl.extension.nodeLLMSendMultipleToolResults
import ai.koog.agents.core.dsl.extension.onAssistantMessage
import ai.koog.agents.core.dsl.extension.onMultipleToolCalls
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

data class SentTransfer(
    val senderId: Int,
    val amount: Int,
    val recipientId: Int,
    val purpose: String,
)

class TransferLog {
    private val transfers = mutableListOf<SentTransfer>()

    fun record(t: SentTransfer) {
        transfers.add(t)
    }

    fun all(): List<SentTransfer> = transfers.toList()
}

data class Contact(val id: Int, val name: String, val surname: String, val phone: String)

val contactList = listOf(
    Contact(100, "Alice", "Smith", "+1 415 555 1234"),
    Contact(101, "Bob", "Johnson", "+49 151 23456789"),
    Contact(102, "Charlie", "Williams", "+36 20 123 4567"),
    Contact(103, "Daniel", "Anderson", "+46 70 123 45 67"),
    Contact(104, "Daniel", "Garcia", "+34 612 345 678"),
)

@LLMDescription("Tools for money transfers and account information")
class MoneyTransferTools(private val transferLog: TransferLog) : ToolSet {
    @Tool
    @LLMDescription("Returns the user's contacts")
    fun getContacts(@LLMDescription("User id") userId: Int): String =
        contactList.joinToString("\n") { contact ->
            "${contact.id}: ${contact.name} ${contact.surname} (${contact.phone})"
        }

    @Tool
    @LLMDescription("Returns the user's balance")
    fun getBalance(@LLMDescription("User id") userId: Int): String = "Balance: 200.0 EUR"

    @Tool
    @LLMDescription("Returns the default currency")
    fun getDefaultCurrency(@LLMDescription("User id") userId: Int): String = "EUR"

    @Tool
    @LLMDescription("Returns an exchange rate for a currency pair")
    fun getExchangeRate(
        @LLMDescription("From currency") from: String,
        @LLMDescription("To currency") to: String,
    ): String {
        val rates = mapOf(
            "EUR:USD" to "1.10",
            "USD:EUR" to "0.91",
            "EUR:GBP" to "0.85",
            "GBP:EUR" to "1.18",
            "EUR:HUF" to "390.00",
            "HUF:EUR" to "0.0026",
            "EUR:SEK" to "11.00",
            "SEK:EUR" to "0.091",
        )
        return rates["${from.uppercase()}:${to.uppercase()}"] ?: "No information"
    }

    @Tool
    @LLMDescription("Sends money to a contact")
    fun sendMoney(
        @LLMDescription("Sender id") senderId: Int,
        @LLMDescription("Amount") amount: Int,
        @LLMDescription("Recipient id") recipientId: Int,
        @LLMDescription("Purpose") purpose: String,
    ): String {
        if (contactList.none { it.id == recipientId }) {
            return "Invalid recipient."
        }

        transferLog.record(
            SentTransfer(
                senderId = senderId,
                amount = amount,
                recipientId = recipientId,
                purpose = purpose,
            ),
        )
        return "Money was sent."
    }
}

private val moneyTransferStrategy = strategy<String, String>("money-transfer") {
    val callLLM by nodeLLMRequestMultiple()
    val executeTools by nodeExecuteMultipleTools(parallelTools = true)
    val sendResults by nodeLLMSendMultipleToolResults()

    edge(nodeStart forwardTo callLLM)
    edge((callLLM forwardTo nodeFinish) transformed { it.first() } onAssistantMessage { true })
    edge((callLLM forwardTo executeTools) onMultipleToolCalls { true })
    edge(executeTools forwardTo sendResults)
    edge((sendResults forwardTo executeTools) onMultipleToolCalls { true })
    edge((sendResults forwardTo nodeFinish) transformed { it.first() } onAssistantMessage { true })
}

fun buildAgent(
    executor: PromptExecutor,
    transferLog: TransferLog,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry { tools(MoneyTransferTools(transferLog).asTools()) }
    val cfg = AIAgentConfig(
        prompt = prompt("money-transfer") {
            system(
                "You are a banking assistant. Use tools for contacts, balances, exchange rates, " +
                    "and money transfers. Do not ask for console input.",
            )
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 50,
    )

    return AIAgent(
        promptExecutor = executor,
        strategy = moneyTransferStrategy,
        agentConfig = cfg,
        toolRegistry = toolRegistry,
    ) {
        installExtraFeatures()
    }
}
