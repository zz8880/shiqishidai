package com.shiqi.assistant.engine

import com.shiqi.assistant.model.MathSolveResult
import com.shiqi.assistant.model.OCRResult

class MathSolver {

    companion object {
        private val MATH_KEYWORDS = listOf("请回答", "回答", "刷新", "请")

        private val PATTERNS = listOf(
            Regex("""(\d+)[xX\*×](\d+)=\?"""),
            Regex("""(\d+)[xX\*×](\d+)"""),
            Regex("""(\d+)[\-+*/÷](\d+)=\?"""),
            Regex("""(\d+)[\-+*/xX×÷](\d+)"""),
            Regex("""(\d+)[\-+*/xX×÷]+(\d+)=\?"""),
            Regex("""(\d+)[\-+](\d+)=\?""")
        )
    }

    fun solve(ocrResults: List<OCRResult>): MathSolveResult {
        // Check for math keywords
        val hasKeyword = ocrResults.any { result ->
            MATH_KEYWORDS.any { keyword -> result.text.contains(keyword) }
        }

        // Try to find and solve expression
        val expression = findMathExpression(ocrResults)
        if (expression == null) {
            return if (hasKeyword) {
                // Keyword found but no expression - look for refresh button
                val refresh = findRefreshButton(ocrResults)
                MathSolveResult(status = "keyword_detected", refreshResult = refresh)
            } else {
                MathSolveResult(status = "none")
            }
        }

        val answer = safeEval(expression.second)
        if (answer.isNaN()) {
            val refresh = findRefreshButton(ocrResults)
            return MathSolveResult(status = "answer_not_found", refreshResult = refresh)
        }

        // Find answer position in OCR results
        val answerResult = findAnswerPosition(ocrResults, answer)
        if (answerResult != null) {
            return MathSolveResult(
                status = "success",
                answer = answer,
                answerResult = answerResult
            )
        }

        // Answer not found in OCR results - look for refresh button
        val refresh = findRefreshButton(ocrResults)
        return MathSolveResult(
            status = "answer_not_found",
            answer = answer,
            refreshResult = refresh
        )
    }

    private fun findMathExpression(ocrResults: List<OCRResult>): Pair<String, String>? {
        for (result in ocrResults) {
            val text = cleanText(result.text)
            for (pattern in PATTERNS) {
                val match = pattern.find(text)
                if (match != null) {
                    var expr = match.groupValues[0]
                    // Extract part before = if present
                    if (expr.contains("=")) {
                        expr = expr.substringBefore("=")
                    }
                    expr = normalizeExpression(expr)
                    if (isValidExpression(expr)) {
                        return Pair(result.text, expr)
                    }
                }
            }
        }
        return null
    }

    private fun cleanText(text: String): String {
        return text
            .replace(" ", "")
            .replace("　", "")
            .replace("？", "?")
            .replace("＝", "=")
    }

    private fun normalizeExpression(expr: String): String {
        return expr
            .replace("×", "*")
            .replace("x", "*")
            .replace("X", "*")
            .replace("÷", "/")
            .replace("＋", "+")
            .replace("－", "-")
            .replace(Regex("[\\uff10-\\uff19]")) { match ->
                (match.value[0].code - 0xFF10).toString()
            }
    }

    private fun isValidExpression(expr: String): Boolean {
        return expr.matches(Regex("""^[\d+\-*/.()]+$"""))
    }

    private fun safeEval(expression: String): Double {
        if (!isValidExpression(expression)) return Double.NaN
        return try {
            evalSimple(expression)
        } catch (e: Exception) {
            Double.NaN
        }
    }

    private fun evalSimple(expr: String): Double {
        // Simple recursive descent parser for +, -, *, /
        val parser = ExpressionParser(expr)
        return parser.parse()
    }

    private fun findAnswerPosition(
        ocrResults: List<OCRResult>,
        answer: Double
    ): OCRResult? {
        val answerInt = answer.toInt()
        val answerFormats = mutableListOf<String>()
        answerFormats.add(answerInt.toString())
        if (answer != answerInt.toDouble()) {
            answerFormats.add(answer.toString())
        }

        for (result in ocrResults) {
            val cleanText = cleanText(result.text)
            // Convert fullwidth digits in OCR text
            val normalizedText = normalizeExpression(cleanText)

            // Exact string match
            for (fmt in answerFormats) {
                if (normalizedText == fmt) {
                    return result
                }
            }

            // Numeric match
            try {
                val textValue = normalizedText.toDouble()
                if (Math.abs(textValue - answer) < 0.001) {
                    return result
                }
            } catch (_: NumberFormatException) {
            }
        }
        return null
    }

    private fun findRefreshButton(ocrResults: List<OCRResult>): OCRResult? {
        val refreshKeywords = listOf("刷新", "重试")
        return ocrResults.find { result ->
            refreshKeywords.any { keyword -> result.text.contains(keyword) }
        }
    }
}

private class ExpressionParser(private val expr: String) {
    private var pos = 0

    fun parse(): Double {
        var result = parseTerm()
        while (pos < expr.length) {
            val ch = expr[pos]
            if (ch == '+') {
                pos++
                result += parseTerm()
            } else if (ch == '-') {
                pos++
                result -= parseTerm()
            } else {
                break
            }
        }
        return result
    }

    private fun parseTerm(): Double {
        var result = parseFactor()
        while (pos < expr.length) {
            val ch = expr[pos]
            if (ch == '*') {
                pos++
                result *= parseFactor()
            } else if (ch == '/') {
                pos++
                val divisor = parseFactor()
                if (divisor == 0.0) throw ArithmeticException("Division by zero")
                result /= divisor
            } else {
                break
            }
        }
        return result
    }

    private fun parseFactor(): Double {
        if (pos < expr.length && expr[pos] == '(') {
            pos++ // skip (
            val result = parse()
            if (pos < expr.length && expr[pos] == ')') pos++ // skip )
            return result
        }
        return parseNumber()
    }

    private fun parseNumber(): Double {
        val start = pos
        while (pos < expr.length && (expr[pos].isDigit() || expr[pos] == '.')) {
            pos++
        }
        if (pos == start) throw IllegalArgumentException("Expected number at position $pos")
        return expr.substring(start, pos).toDouble()
    }
}
