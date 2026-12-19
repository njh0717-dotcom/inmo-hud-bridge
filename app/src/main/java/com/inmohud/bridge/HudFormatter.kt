package com.inmohud.bridge

data class RawNavNotification(
    val packageName: String,
    val title: String,
    val text: String,
    val bigText: String,
    val subText: String,
    val isOngoing: Boolean,
    val timestampMs: Long
)

data class HudMessage(
    val title: String,
    val body: String
) {
    val combined: String
        get() = if (body.isBlank()) title else "$title | $body"
}

sealed class FormatResult {
    data class Ready(val message: HudMessage) : FormatResult()
    data class Skipped(val reason: String) : FormatResult()
}

object HudFormatter {

    private const val MAX_LINE_LEN = 38

    private val BOILERPLATE_ONLY = setOf(
        "길안내 중",
        "길안내 진행 중",
        "도보 길안내 중",
        "도보 길안내 진행 중",
        "내비게이션 실행 중",
        "안내 중",
        "경로 안내 중",
        "네이버 지도",
        "카카오맵",
        "티맵",
        "OsmAnd",
        "Navigation active"
    )

    private val DIRECTION_RULES: List<Pair<Regex, String>> = listOf(
        Regex("(?i)(우회전|오른쪽\\s*방향|오른쪽으로|turn\\s+right|keep\\s+right)") to "↱ 우회전",
        Regex("(?i)(좌회전|왼쪽\\s*방향|왼쪽으로|turn\\s+left|keep\\s+left)") to "↰ 좌회전",
        Regex("(?i)(유턴|u\\s*-?\\s*turn|u턴)") to "↶ 유턴",
        Regex("(?i)(직진|계속\\s*이동|go\\s+straight|continue)") to "↑ 직진",
        Regex("(?i)(목적지\\s*도착|도착했습니다|arrived|destination)") to "◎ 도착",
        Regex("(?i)(하차\\s*알림|하차하세요|내리세요|이번\\s*정류장\\s*하차)") to "↓ 하차",
        Regex("(?i)(승차|탑승)") to "↑ 탑승",
        Regex("(?i)(환승)") to "⇄ 환승"
    )

    private val DISTANCE_SPACE = Regex("(\\d+(?:\\.\\d+)?)\\s*(m|km|미터|킬로미터)", RegexOption.IGNORE_CASE)
    private val LINE_BREAKS = Regex("\\r\\n|\\n")
    private val MULTI_SPACE = Regex("\\s+")

    fun format(raw: RawNavNotification): FormatResult {
        val primary = cleanText(raw.title)
        val secondarySource = if (raw.bigText.isNotBlank()) raw.bigText else raw.text
        val secondary = cleanText(secondarySource)

        if (primary.isBlank() && secondary.isBlank()) {
            return FormatResult.Skipped("빈 알림")
        }

        if (isBoilerplateOnly(primary, secondary)) {
            return FormatResult.Skipped("고정 상태 알림(턴바이턴 정보 없음)")
        }

        val normalizedPrimary = applyHudSymbols(compactDistance(primary))
        val normalizedSecondary = applyHudSymbols(compactDistance(secondary))

        val (hudTitle, hudBody) = when {
            normalizedPrimary.isBlank() -> truncateSafe(normalizedSecondary) to ""
            normalizedSecondary.isBlank() || normalizedSecondary == normalizedPrimary ->
                truncateSafe(normalizedPrimary) to ""
            normalizedSecondary.startsWith(normalizedPrimary) -> {
                val remainder = normalizedSecondary.removePrefix(normalizedPrimary).trim(' ', '-', ':', '·', '/')
                truncateSafe(normalizedPrimary) to truncateSafe(remainder)
            }
            else -> truncateSafe(normalizedPrimary) to truncateSafe(normalizedSecondary)
        }

        return FormatResult.Ready(HudMessage(title = hudTitle, body = hudBody))
    }

    fun compactHudSymbol(text: String): String = applyHudSymbols(compactDistance(cleanText(text)))

    private fun isBoilerplateOnly(primary: String, secondary: String): Boolean {
        val pBoiler = primary.isBlank() || BOILERPLATE_ONLY.any { primary.equals(it, ignoreCase = true) }
        val sBoiler = secondary.isBlank() || BOILERPLATE_ONLY.any { secondary.equals(it, ignoreCase = true) }
        return pBoiler && sBoiler
    }

    private fun cleanText(input: String): String {
        return input
            .replace(LINE_BREAKS, " ")
            .replace(MULTI_SPACE, " ")
            .trim()
    }

    private fun compactDistance(input: String): String {
        return DISTANCE_SPACE.replace(input) { m ->
            val num = m.groupValues[1]
            val unit = when (m.groupValues[2].lowercase()) {
                "미터", "m" -> "m"
                "킬로미터", "km" -> "km"
                else -> m.groupValues[2]
            }
            "$num$unit"
        }
    }

    private fun applyHudSymbols(input: String): String {
        var result = input
        for ((pattern, replacement) in DIRECTION_RULES) {
            if (pattern.containsMatchIn(result)) {
                result = pattern.replace(result, replacement)
            }
        }
        return result.replace(MULTI_SPACE, " ").trim()
    }

    fun truncateSafe(input: String, maxLen: Int = MAX_LINE_LEN): String {
        if (input.length <= maxLen) return input
        var cut = maxLen - 1
        if (cut > 0 && Character.isHighSurrogate(input[cut - 1])) {
            cut -= 1
        }
        return input.substring(0, cut).trimEnd() + "…"
    }
}

class HudDeduplicator(private val debounceMs: Long = 2500L) {
    private var lastPayload: String? = null
    private var lastSentAtMs: Long = 0L

    @Synchronized
    fun shouldDispatch(message: HudMessage, nowMs: Long): Boolean {
        val payload = message.combined
        if (payload == lastPayload) {
            return false
        }
        val elapsed = nowMs - lastSentAtMs
        val sameDirection = extractSymbol(payload) != null && extractSymbol(payload) == extractSymbol(lastPayload)
        if (sameDirection && elapsed < debounceMs) {
            return false
        }
        lastPayload = payload
        lastSentAtMs = nowMs
        return true
    }

    @Synchronized
    fun reset() {
        lastPayload = null
        lastSentAtMs = 0L
    }

    private fun extractSymbol(text: String?): Char? {
        if (text.isNullOrEmpty()) return null
        return text.firstOrNull { it in listOf('↱', '↰', '↶', '↑', '◎', '↓', '⇄') }
    }
}
