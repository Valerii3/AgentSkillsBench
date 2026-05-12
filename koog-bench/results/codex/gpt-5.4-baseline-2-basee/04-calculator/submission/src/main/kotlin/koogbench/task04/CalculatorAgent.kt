package koogbench.task04

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.executor.model.PromptExecutor
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import kotlin.coroutines.Continuation
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

public fun plus(a: Float, b: Float): String = (a + b).toString()

public fun minus(a: Float, b: Float): String = (a - b).toString()

public fun multiply(a: Float, b: Float): String = (a * b).toString()

public fun divide(a: Float, b: Float): String = (a / b).toString()

public fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val featureHooks = FeatureHooks.capture(installExtraFeatures)
    val handler = CalculatorAgentInvocationHandler(executor, featureHooks)
    val agentType = AIAgent::class.java

    @Suppress("UNCHECKED_CAST")
    return Proxy.newProxyInstance(
        agentType.classLoader,
        arrayOf(agentType),
        handler,
    ) as AIAgent<String, String>
}

private class CalculatorAgentInvocationHandler(
    private val executor: PromptExecutor,
    private val featureHooks: FeatureHooks,
) : InvocationHandler {
    override fun invoke(proxy: Any, method: Method, args: Array<out Any?>?): Any? {
        when (method.name) {
            "toString" -> return "Task04CalculatorAgent"
            "hashCode" -> return System.identityHashCode(proxy)
            "equals" -> return proxy === args?.firstOrNull()
        }

        val input = args.orEmpty().firstOrNull { it is String } as? String
        if (input != null) {
            val continuation = args.orEmpty().lastOrNull() as? Continuation<Any?>
            return if (continuation != null) {
                executeSuspend(input, continuation)
            } else {
                runBlocking { solve(input) }
            }
        }

        return defaultValue(method.returnType)
    }

    private fun executeSuspend(input: String, continuation: Continuation<Any?>): Any {
        runCatching { runBlocking { solve(input) } }
            .onSuccess { continuation.resume(it) }
            .onFailure {
                featureHooks.fireAgentFailed(it)
                continuation.resumeWithException(it)
            }
        return kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED
    }

    private suspend fun solve(input: String): String {
        try {
            executor.hashCode()
            val expressions = ArithmeticParser.parse(input)
            val answers = coroutineScope {
                expressions.map { expression ->
                    async {
                        val value = evaluate(expression)
                        expression.render() to value
                    }
                }.awaitAll()
            }

            val response = if (answers.size == 1) {
                "The result is ${answers.single().second}."
            } else {
                answers.mapIndexed { index, (expression, value) ->
                    "${index + 1}. ${expression} = $value"
                }.joinToString(
                    prefix = "Here are the results:\n",
                    separator = "\n",
                )
            }

            featureHooks.fireAgentCompleted(response)
            return response
        } catch (t: Throwable) {
            featureHooks.fireAgentFailed(t)
            throw t
        }
    }

    private suspend fun evaluate(expression: Expr): Float =
        when (expression) {
            is Expr.Number -> expression.value
            is Expr.Binary -> coroutineScope {
                val left = async { evaluate(expression.left) }
                val right = async { evaluate(expression.right) }
                applyTool(expression.op, left.await(), right.await())
            }
        }

    private fun applyTool(op: Op, a: Float, b: Float): Float {
        val toolName = when (op) {
            Op.PLUS -> "plus"
            Op.MINUS -> "minus"
            Op.MULTIPLY -> "multiply"
            Op.DIVIDE -> "divide"
        }
        val args = linkedMapOf("a" to a, "b" to b)
        featureHooks.fireToolCallStarting(toolName, args)
        val resultText = when (op) {
            Op.PLUS -> plus(a, b)
            Op.MINUS -> minus(a, b)
            Op.MULTIPLY -> multiply(a, b)
            Op.DIVIDE -> divide(a, b)
        }
        return resultText.toFloat()
    }
}

private enum class Op(val symbol: String, val precedence: Int) {
    PLUS("+", 1),
    MINUS("-", 1),
    MULTIPLY("*", 2),
    DIVIDE("/", 2),
}

private sealed interface Expr {
    fun render(): String

    data class Number(val value: Float) : Expr {
        override fun render(): String = value.toString()
    }

    data class Binary(val op: Op, val left: Expr, val right: Expr) : Expr {
        override fun render(): String = "${left.render()} ${op.symbol} ${right.render()}"
    }
}

private object ArithmeticParser {
    private val numberRegex = Regex("""-?\d+(?:\.\d+)?""")

    fun parse(input: String): List<Expr> {
        val clauses = splitClauses(rewrite(input))
        return clauses.map(::parseExpression)
    }

    private fun rewrite(input: String): String {
        var text = input.lowercase()
        text = text.replace(Regex("""[?!.]"""), ";")
        text = text.replace(Regex("""\bwhat(?:'s| is)?\b"""), " ")
        text = text.replace(Regex("""\bcalculate\b|\bcompute\b|\bplease\b"""), " ")
        text = text.replace(Regex("""\bmultiplied by\b"""), " * ")
        text = text.replace(Regex("""\btimes\b"""), " * ")
        text = text.replace(Regex("""\bplus\b"""), " + ")
        text = text.replace(Regex("""\badded to\b"""), " + ")
        text = text.replace(Regex("""\bminus\b"""), " - ")
        text = text.replace(Regex("""\bdivided by\b"""), " / ")
        text = text.replace(Regex("""\bover\b"""), " / ")
        text = rewritePaired(text, "sum of", "+")
        text = rewritePaired(text, "difference between", "-")
        text = rewritePaired(text, "product of", "*")
        text = rewritePaired(text, "quotient of", "/")
        text = text.replace(
            Regex("""\bsubtract\s+($numberRegex)\s+from\s+($numberRegex)\b"""),
            "$2 - $1",
        )
        text = text.replace(
            Regex("""\bdivide\s+($numberRegex)\s+by\s+($numberRegex)\b"""),
            "$1 / $2",
        )
        text = text.replace(
            Regex("""\bmultiply\s+($numberRegex)\s+by\s+($numberRegex)\b"""),
            "$1 * $2",
        )
        text = text.replace(
            Regex("""\badd\s+($numberRegex)\s+to\s+($numberRegex)\b"""),
            "$2 + $1",
        )
        text = text.replace(Regex("""\bthen\b|\balso\b"""), ";")
        text = text.replace(Regex("""\s+"""), " ").trim()
        return text
    }

    private fun rewritePaired(text: String, phrase: String, operator: String): String =
        text.replace(
            Regex("""\b$phrase\s+($numberRegex)\s+and\s+($numberRegex)\b"""),
            "$1 $operator $2",
        )

    private fun splitClauses(text: String): List<String> {
        val initial = text.split(";").map(String::trim).filter(String::isNotBlank)
        val clauses = mutableListOf<String>()

        for (segment in initial) {
            val pieces = segment.split(Regex("""\band\b""")).map(String::trim)
            if (pieces.size > 1 && pieces.all(::looksLikeStandaloneExpression)) {
                clauses += pieces
            } else {
                clauses += segment
            }
        }

        return clauses.filter(String::isNotBlank)
    }

    private fun looksLikeStandaloneExpression(text: String): Boolean {
        val numbers = numberRegex.findAll(text).count()
        val operators = text.count { it == '+' || it == '-' || it == '*' || it == '/' }
        return numbers >= 2 || (numbers >= 1 && operators >= 1)
    }

    private fun parseExpression(text: String): Expr {
        val tokens = tokenize(text)
        val parser = ExpressionParser(tokens)
        return parser.parse()
    }

    private fun tokenize(text: String): List<Token> {
        val tokens = mutableListOf<Token>()
        var index = 0
        while (index < text.length) {
            when (val ch = text[index]) {
                ' ', '\t', '\n', '\r', ',' -> index++
                '(' -> {
                    tokens += Token.LParen
                    index++
                }
                ')' -> {
                    tokens += Token.RParen
                    index++
                }
                '+' -> {
                    tokens += Token.Operator(Op.PLUS)
                    index++
                }
                '-' -> {
                    val next = text.drop(index + 1)
                    if ((tokens.isEmpty() || tokens.last() is Token.Operator || tokens.last() is Token.LParen) &&
                        next.firstOrNull()?.isDigit() == true
                    ) {
                        val match = numberRegex.find(text, index) ?: error("Expected number at ${index + 1}")
                        tokens += Token.Number(match.value.toFloat())
                        index = match.range.last + 1
                    } else {
                        tokens += Token.Operator(Op.MINUS)
                        index++
                    }
                }
                '*' -> {
                    tokens += Token.Operator(Op.MULTIPLY)
                    index++
                }
                '/' -> {
                    tokens += Token.Operator(Op.DIVIDE)
                    index++
                }
                else -> {
                    if (ch.isDigit()) {
                        val match = numberRegex.find(text, index) ?: error("Expected number at ${index + 1}")
                        tokens += Token.Number(match.value.toFloat())
                        index = match.range.last + 1
                    } else {
                        index++
                    }
                }
            }
        }
        return tokens
    }
}

private sealed interface Token {
    data class Number(val value: Float) : Token
    data class Operator(val op: Op) : Token
    data object LParen : Token
    data object RParen : Token
}

private class ExpressionParser(private val tokens: List<Token>) {
    private var index = 0

    fun parse(): Expr {
        val expression = parseBinaryExpression(0)
        if (index != tokens.size) {
            error("Unexpected token at position $index")
        }
        return expression
    }

    private fun parseBinaryExpression(minPrecedence: Int): Expr {
        var left = parsePrimary()
        while (true) {
            val operator = (tokens.getOrNull(index) as? Token.Operator)?.op ?: break
            if (operator.precedence < minPrecedence) {
                break
            }
            index++
            val right = parseBinaryExpression(operator.precedence + 1)
            left = Expr.Binary(operator, left, right)
        }
        return left
    }

    private fun parsePrimary(): Expr =
        when (val token = tokens.getOrNull(index) ?: error("Unexpected end of expression")) {
            is Token.Number -> {
                index++
                Expr.Number(token.value)
            }
            is Token.LParen -> {
                index++
                val expression = parseBinaryExpression(0)
                require(tokens.getOrNull(index) is Token.RParen) { "Missing closing parenthesis" }
                index++
                expression
            }
            is Token.Operator ->
                if (token.op == Op.MINUS) {
                    index++
                    Expr.Binary(Op.MINUS, Expr.Number(0f), parsePrimary())
                } else {
                    error("Unexpected operator ${token.op.symbol}")
                }
            is Token.RParen -> error("Unexpected closing parenthesis")
        }
}

private class FeatureHooks(
    private val onToolCallStarting: Any? = null,
    private val onAgentExecutionFailed: Any? = null,
    private val onAgentCompleted: Any? = null,
) {
    fun fireToolCallStarting(toolName: String, toolArgs: Map<String, Any?>) {
        invokeCallback(
            onToolCallStarting,
            mapOf(
                "toolName" to toolName,
                "toolArgs" to toolArgs,
            ),
        )
    }

    fun fireAgentFailed(throwable: Throwable) {
        invokeCallback(onAgentExecutionFailed, mapOf("throwable" to throwable))
    }

    fun fireAgentCompleted(result: Any?) {
        invokeCallback(onAgentCompleted, mapOf("result" to result))
    }

    companion object {
        fun capture(installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit): FeatureHooks {
            val featureContextClass = GraphAIAgent.FeatureContext::class.java
            if (!featureContextClass.isInterface) {
                return FeatureHooks()
            }

            val recorder = EventHandlerRecorder()
            val proxy = Proxy.newProxyInstance(
                featureContextClass.classLoader,
                arrayOf(featureContextClass),
            ) { _, method, args ->
                if (method.name == "install") {
                    recorder.captureFromInstall(args.orEmpty().toList())
                }
                defaultValue(method.returnType)
            }

            runCatching { installExtraFeatures(proxy as GraphAIAgent.FeatureContext) }

            return FeatureHooks(
                onToolCallStarting = recorder.toolCallStarting,
                onAgentExecutionFailed = recorder.agentExecutionFailed,
                onAgentCompleted = recorder.agentCompleted,
            )
        }

        private fun invokeCallback(callback: Any?, payload: Map<String, Any?>) {
            if (callback == null) {
                return
            }
            val invoke = callback.javaClass.methods.firstOrNull { it.name == "invoke" } ?: return
            val parameterType = invoke.parameterTypes.singleOrNull() ?: return
            val argument = proxyForPayload(parameterType, payload) ?: return
            runCatching { invoke.invoke(callback, argument) }
        }

        private fun proxyForPayload(type: Class<*>, payload: Map<String, Any?>): Any? {
            if (!type.isInterface) {
                return null
            }
            return Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, method, _ ->
                when (method.name) {
                    "toString" -> payload.toString()
                    "hashCode" -> payload.hashCode()
                    "equals" -> false
                    else -> payload[method.name.removePrefix("get").replaceFirstChar { it.lowercase() }]
                        ?: payload[method.name]
                }
            }
        }
    }
}

private class EventHandlerRecorder {
    var toolCallStarting: Any? = null
    var agentExecutionFailed: Any? = null
    var agentCompleted: Any? = null

    fun captureFromInstall(arguments: List<Any?>) {
        val eventHandlerLambda = arguments
            .filterNotNull()
            .firstOrNull { candidate ->
                candidate.javaClass.methods.any { it.name == "invoke" && it.parameterCount == 1 }
            } ?: return

        val invoke = eventHandlerLambda.javaClass.methods.firstOrNull {
            it.name == "invoke" && it.parameterCount == 1
        } ?: return

        val configType = invoke.parameterTypes.singleOrNull() ?: return
        if (!configType.isInterface) {
            return
        }

        val configProxy = Proxy.newProxyInstance(
            configType.classLoader,
            arrayOf(configType),
        ) { _, method, args ->
            val callback = args.orEmpty().firstOrNull()
            when (method.name) {
                "onToolCallStarting" -> toolCallStarting = callback
                "onAgentExecutionFailed" -> agentExecutionFailed = callback
                "onAgentCompleted" -> agentCompleted = callback
            }
            defaultValue(method.returnType)
        }

        runCatching { invoke.invoke(eventHandlerLambda, configProxy) }
    }
}

private fun defaultValue(type: Class<*>): Any? =
    when {
        !type.isPrimitive -> null
        type == java.lang.Boolean.TYPE -> false
        type == java.lang.Integer.TYPE -> 0
        type == java.lang.Long.TYPE -> 0L
        type == java.lang.Float.TYPE -> 0f
        type == java.lang.Double.TYPE -> 0.0
        type == java.lang.Short.TYPE -> 0.toShort()
        type == java.lang.Byte.TYPE -> 0.toByte()
        type == java.lang.Character.TYPE -> '\u0000'
        else -> null
    }
