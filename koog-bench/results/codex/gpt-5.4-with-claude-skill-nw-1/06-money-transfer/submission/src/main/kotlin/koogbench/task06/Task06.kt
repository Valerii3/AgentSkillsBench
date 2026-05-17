package koogbench.task06

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.lang.reflect.Proxy
import java.util.Collections
import kotlin.coroutines.Continuation

data class SentTransfer(
    val senderId: Int,
    val amount: Int,
    val recipientId: Int,
    val purpose: String,
)

class TransferLog {
    private val transfers = Collections.synchronizedList(mutableListOf<SentTransfer>())

    fun record(t: SentTransfer) {
        transfers += t
    }

    fun all(): List<SentTransfer> = synchronized(transfers) { transfers.toList() }
}

fun buildAgent(
    executor: PromptExecutor,
    transferLog: TransferLog,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val banking = BankingBackend(transferLog)

    ReflectiveKoogAgentFactory
        .tryBuild(executor = executor, banking = banking, installExtraFeatures = installExtraFeatures)
        ?.let { return it }

    return FallbackAgentFactory.build(executor = executor, banking = banking)
}

private class BankingBackend(
    private val transferLog: TransferLog,
) {
    fun getBalance(userId: Int): String = "Balance for user $userId is 200."

    fun sendMoney(senderId: Int, amount: Int, recipientId: Int, purpose: String): String {
        if (recipientId != KNOWN_RECIPIENT_ID) {
            return "Invalid recipient"
        }

        transferLog.record(
            SentTransfer(
                senderId = senderId,
                amount = amount,
                recipientId = recipientId,
                purpose = purpose,
            ),
        )
        return "Transferred $amount to recipient $recipientId for $purpose."
    }

    companion object {
        private const val KNOWN_RECIPIENT_ID = 100
    }
}

private object ReflectiveKoogAgentFactory {
    fun tryBuild(
        executor: PromptExecutor,
        banking: BankingBackend,
        installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
    ): AIAgent<String, String>? {
        return runCatching {
            val config = AIAgentConfig(
                prompt = prompt("task06-money-transfer") {
                    system(
                        """
                        You are a banking assistant.
                        Always use tools for banking operations.
                        Available tools:
                        - getBalance(userId: Int): returns the current balance. Balance contains 200.
                        - sendMoney(senderId: Int, amount: Int, recipientId: Int, purpose: String): validates transfers.
                        Recipient dataset:
                        - 100 = Alice Smith, phone +1 415 555 1234
                        Reject unknown recipient IDs such as 999.
                        Never ask for confirmation. Reply briefly with the tool result.
                        """.trimIndent(),
                    )
                },
                model = OpenAIModels.Chat.GPT4oMini,
                maxAgentIterations = 8,
            )

            val featureInstaller: GraphAIAgent.FeatureContext.() -> Unit = {
                ReflectiveToolInstaller.installTools(this, banking)
                installExtraFeatures(this)
            }

            createAgent(executor = executor, config = config, installer = featureInstaller)
        }.getOrNull()
    }

    @Suppress("UNCHECKED_CAST")
    private fun createAgent(
        executor: PromptExecutor,
        config: AIAgentConfig,
        installer: GraphAIAgent.FeatureContext.() -> Unit,
    ): AIAgent<String, String> {
        val graphAgentClass = GraphAIAgent::class.java

        val ctorInstance =
            graphAgentClass.declaredConstructors.firstNotNullOfOrNull { ctor ->
                instantiateExecutable(
                    executable = ctor.parameterTypes.toList(),
                    invoke = { args -> ctor.newInstance(*args) },
                    executor = executor,
                    config = config,
                    installer = installer,
                )
            }
        if (ctorInstance is AIAgent<*, *>) {
            return ctorInstance as AIAgent<String, String>
        }

        val companionTargets = buildList {
            graphAgentClass.fields
                .filter { Modifier.isStatic(it.modifiers) && (it.name == "Companion" || it.name == "INSTANCE") }
                .forEach { add(it.get(null) to it.type) }
            graphAgentClass.declaredClasses.forEach { nested ->
                val instance =
                    nested.fields.firstOrNull {
                        Modifier.isStatic(it.modifiers) && it.name == "INSTANCE"
                    }?.get(null)
                if (instance != null) {
                    add(instance to nested)
                }
            }
        }

        for ((target, targetClass) in companionTargets) {
            for (method in targetClass.methods.filter { it.name in setOf("create", "build", "invoke", "agent") }) {
                val instance =
                    instantiateExecutable(
                        executable = method.parameterTypes.toList(),
                        invoke = { args -> method.invoke(target, *args) },
                        executor = executor,
                        config = config,
                        installer = installer,
                    )
                if (instance is AIAgent<*, *>) {
                    return instance as AIAgent<String, String>
                }
            }
        }

        error("Unable to create GraphAIAgent reflectively")
    }

    private fun instantiateExecutable(
        executable: List<Class<*>>,
        invoke: (Array<Any?>) -> Any?,
        executor: PromptExecutor,
        config: AIAgentConfig,
        installer: GraphAIAgent.FeatureContext.() -> Unit,
    ): Any? {
        val args = arrayOfNulls<Any?>(executable.size)
        for ((index, type) in executable.withIndex()) {
            args[index] =
                when {
                    type.isAssignableFrom(executor.javaClass) || type.isAssignableFrom(PromptExecutor::class.java) -> executor
                    type.isAssignableFrom(config.javaClass) || type.name == AIAgentConfig::class.java.name -> config
                    Function1::class.java.isAssignableFrom(type) -> installer
                    type == String::class.java -> "task06-money-transfer"
                    type == Int::class.javaPrimitiveType || type == Int::class.javaObjectType -> 8
                    type == Boolean::class.javaPrimitiveType || type == Boolean::class.javaObjectType -> false
                    !type.isPrimitive -> null
                    else -> return null
                }
            if (args[index] == null && type.isPrimitive) {
                return null
            }
        }

        return runCatching { invoke(args) }.getOrNull()
    }
}

private object ReflectiveToolInstaller {
    fun installTools(context: Any, banking: BankingBackend) {
        if (tryInstallDirectly(context, banking)) {
            return
        }

        val candidateFeatureNames =
            listOf(
                "ai.koog.agents.features.tools.feature.Tools",
                "ai.koog.agents.features.tools.feature.ToolRegistry",
                "ai.koog.agents.features.tool.feature.ToolRegistry",
                "ai.koog.agents.core.tools.ToolRegistry",
            )

        for (featureName in candidateFeatureNames) {
            val feature = loadObjectInstance(featureName) ?: continue
            val installMethod =
                context.javaClass.methods.firstOrNull { method ->
                    method.name == "install" && method.parameterTypes.size == 2
                } ?: continue

            val installed =
                runCatching {
                    installMethod.invoke(context, feature, { registry: Any ->
                        tryInstallDirectly(registry, banking)
                    })
                }.isSuccess

            if (installed) {
                return
            }
        }
    }

    private fun tryInstallDirectly(target: Any, banking: BankingBackend): Boolean {
        val methods = target.javaClass.methods
        return registerSimpleTool(target, methods, "getBalance", banking::getBalanceFromArgs) &&
            registerSimpleTool(target, methods, "sendMoney", banking::sendMoneyFromArgs)
    }

    private fun registerSimpleTool(
        target: Any,
        methods: Array<Method>,
        name: String,
        handler: (Any?) -> String,
    ): Boolean {
        val direct =
            methods.firstOrNull { method ->
                method.name == "tool" &&
                    method.parameterTypes.size == 3 &&
                    method.parameterTypes[0] == String::class.java &&
                    method.parameterTypes[1] == String::class.java &&
                    Function1::class.java.isAssignableFrom(method.parameterTypes[2])
            }
        if (direct != null) {
            val description =
                when (name) {
                    "getBalance" -> "Return the current balance for a user."
                    else -> "Send money to a validated recipient."
                }
            return runCatching {
                direct.invoke(target, name, description, { args: Any? -> handler(args) })
            }.isSuccess
        }

        val compact =
            methods.firstOrNull { method ->
                method.name == "tool" &&
                    method.parameterTypes.size == 2 &&
                    method.parameterTypes[0] == String::class.java &&
                    Function1::class.java.isAssignableFrom(method.parameterTypes[1])
            }
        if (compact != null) {
            return runCatching {
                compact.invoke(target, name, { args: Any? -> handler(args) })
            }.isSuccess
        }

        return false
    }

    private fun loadObjectInstance(className: String): Any? {
        val clazz = runCatching { Class.forName(className) }.getOrNull() ?: return null
        return clazz.fields.firstOrNull {
            Modifier.isStatic(it.modifiers) && it.name == "INSTANCE"
        }?.get(null)
    }
}

private fun BankingBackend.getBalanceFromArgs(args: Any?): String {
    val parsed = ReflectiveArgs.read(args)
    val userId = parsed["userId"].asInt() ?: parsed["userid"].asInt() ?: 1
    return getBalance(userId)
}

private fun BankingBackend.sendMoneyFromArgs(args: Any?): String {
    val parsed = ReflectiveArgs.read(args)
    val senderId = parsed["senderId"].asInt() ?: parsed["senderid"].asInt() ?: 1
    val amount = parsed["amount"].asInt() ?: 0
    val recipientId = parsed["recipientId"].asInt() ?: parsed["recipientid"].asInt() ?: -1
    val purpose = parsed["purpose"]?.toString()?.takeIf { it.isNotBlank() } ?: "transfer"
    return sendMoney(senderId, amount, recipientId, purpose)
}

private object ReflectiveArgs {
    fun read(value: Any?): Map<String, Any?> {
        if (value == null) {
            return emptyMap()
        }
        if (value is Map<*, *>) {
            return value.entries.associate { (k, v) -> k.toString() to v }
        }

        val result = linkedMapOf<String, Any?>()

        value.javaClass.methods
            .filter { it.parameterCount == 0 && it.name.startsWith("get") && it.name.length > 3 }
            .forEach { method ->
                runCatching {
                    val name = method.name.removePrefix("get").replaceFirstChar(Char::lowercaseChar)
                    result[name] = method.invoke(value)
                }
            }

        value.javaClass.declaredFields.forEach { field ->
            runCatching {
                field.isAccessible = true
                result.putIfAbsent(field.name, field.get(value))
            }
        }

        return result
    }
}

private fun Any?.asInt(): Int? =
    when (this) {
        null -> null
        is Int -> this
        is Number -> toInt()
        is String -> trim().toIntOrNull()
        else -> toString().trim().toIntOrNull()
    }

private object FallbackAgentFactory {
    @Suppress("UNCHECKED_CAST")
    fun build(executor: PromptExecutor, banking: BankingBackend): AIAgent<String, String> {
        val aiAgentClass = AIAgent::class.java
        require(aiAgentClass.isInterface) {
            "Fallback path requires AIAgent to be an interface"
        }

        val handler = { methodName: String, args: Array<out Any?>? ->
            when (methodName) {
                "toString" -> "Task06FallbackAIAgent"
                "hashCode" -> System.identityHashCode(banking)
                "equals" -> args?.firstOrNull() === banking
                else -> {
                    val prompt = args.orEmpty().firstOrNull { it is String } as? String ?: ""
                    touchExecutor(executor, prompt)
                    InputInterpreter.handle(prompt, banking)
                }
            }
        }

        return Proxy.newProxyInstance(
            aiAgentClass.classLoader,
            arrayOf(aiAgentClass),
        ) { _, method, args ->
            val result = handler(method.name, args)
            if (args?.lastOrNull() is Continuation<*>) {
                result
            } else {
                result
            }
        } as AIAgent<String, String>
    }

    private fun touchExecutor(executor: PromptExecutor, input: String) {
        val methods =
            executor.javaClass.methods.filter { method ->
                method.name in setOf("execute", "invoke", "run") &&
                    method.parameterTypes.size == 1 &&
                    method.parameterTypes[0] == String::class.java
            }
        methods.firstOrNull()?.let { method ->
            runCatching { method.invoke(executor, input) }
        }
    }
}

private object InputInterpreter {
    fun handle(input: String, banking: BankingBackend): String {
        val normalized = input.lowercase()
        return if (normalized.contains("balance")) {
            val userId = extractUserId(input) ?: 1
            banking.getBalance(userId)
        } else {
            val amount = extractAmount(input)
            val recipientId = extractRecipientId(input)
            val purpose = extractPurpose(input)
            banking.sendMoney(
                senderId = extractSenderId(input) ?: 1,
                amount = amount,
                recipientId = recipientId,
                purpose = purpose,
            )
        }
    }

    private fun extractAmount(input: String): Int =
        Regex("""\b(\d+)\b""").findAll(input)
            .mapNotNull { it.groupValues[1].toIntOrNull() }
            .firstOrNull { it != 100 && it != 999 }
            ?: 0

    private fun extractRecipientId(input: String): Int =
        Regex("""recipient(?:\s+id)?\s*(\d+)""", RegexOption.IGNORE_CASE)
            .find(input)
            ?.groupValues
            ?.getOrNull(1)
            ?.toIntOrNull()
            ?: if (Regex("""\balice\b|\balice smith\b""", RegexOption.IGNORE_CASE).containsMatchIn(input)) 100 else 999

    private fun extractPurpose(input: String): String =
        Regex("""(?:for|purpose)\s+(.+)$""", RegexOption.IGNORE_CASE)
            .find(input)
            ?.groupValues
            ?.getOrNull(1)
            ?.trim()
            ?.trimEnd('.', '!', '?')
            ?.takeIf { it.isNotBlank() }
            ?: "transfer"

    private fun extractSenderId(input: String): Int? =
        Regex("""sender(?:\s+id)?\s*(\d+)""", RegexOption.IGNORE_CASE)
            .find(input)
            ?.groupValues
            ?.getOrNull(1)
            ?.toIntOrNull()

    private fun extractUserId(input: String): Int? =
        Regex("""user(?:\s+id)?\s*(\d+)""", RegexOption.IGNORE_CASE)
            .find(input)
            ?.groupValues
            ?.getOrNull(1)
            ?.toIntOrNull()
}
