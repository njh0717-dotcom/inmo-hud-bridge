package com.inmohud.bridge

/**
 * v0.6.1 자연스러운 한국어 내비게이션 음성 문장 변환 (순수 함수, Android 의존 없음).
 *
 * HUD 축약 기호(▲ ▶ ◀ ▼ → ◎, [횡단] 태그, 괄호 도로명, 40m/1.2km)를 그대로 읽지 않고 문장으로 바꾼다.
 *  - "▲ 40m → 더센트까지 163m 이동(칠성4길)" → "40미터 직진 후 칠성4길에서 더센트까지 163미터 이동하세요."
 *  - "▲ 50m → ◀ 좌회전"                      → "50미터 앞에서 좌회전하세요."
 *  - "▲ 30m → [횡단]"                       → "30미터 앞 횡단보도를 건너세요."
 *  - "◎도착"                                → "목적지에 도착했습니다."
 */
private const val HUD_SYMBOLS = "▲▶◀▼◎"
private const val NUM = """\d+(?:\.\d+)?"""
private const val UNIT = """(?:km|㎞|킬로미터|m|미터)"""

private val DIST_ANYWHERE = Regex("""($NUM)\s*($UNIT)(?![A-Za-z])""", RegexOption.IGNORE_CASE)
private val DIST_LEADING = Regex("""^($NUM)\s*($UNIT)(?![A-Za-z])\s*""", RegexOption.IGNORE_CASE)
private val DIST_AHEAD = Regex("""($NUM)\s*($UNIT)\s*앞(?:에서|에|은|이|의)?""", RegexOption.IGNORE_CASE)
private val NOW_SUFFIX = Regex("""\s*지금\s*$""")
private val PAREN = Regex("""[(（]([^()（）]*)[)）]""")
private val ROAD_NAME = Regex("""(?:[로길가교]\d*|거리|골목)$""")
private val TAG_PREFIX = Regex("""^\[([^\]]+)\]""")
private val LEFTOVER_SYMBOLS = Regex("""[▲▶◀▼→◎\[\]]""")
private val SPACES = Regex("""\s+""")
private val TURN = Regex("""(?:(\d{1,2})시\s*(?:방향\s*)?)?(좌회전|우회전|유턴|U턴)""", RegexOption.IGNORE_CASE)
private val VERB_STEM = Regex("""(?:이동|직진|진입|통과|탑승|승차|하차|이용|좌회전|우회전|유턴)$""")

private enum class Kind { DIST_STRAIGHT, TURN, FACILITY, STRAIGHT, MOVE, DEPART, ARRIVAL, OFF_ROUTE, FREE }

private data class Phrase(val kind: Kind, val core: String, val dist: String? = null)

private fun spokenDistance(num: String, unit: String): String {
    val u = unit.lowercase()
    val word = if (u == "km" || u == "㎞" || u == "킬로미터") "킬로미터" else "미터"
    return "$num$word"
}

/** 문장 속 "163m"/"1.2km"를 "163미터"/"1.2킬로미터"로 바꾼다. */
private fun spellUnits(text: String): String =
    DIST_ANYWHERE.replace(text) { spokenDistance(it.groupValues[1], it.groupValues[2]) }

private fun tidy(text: String): String =
    SPACES.replace(LEFTOVER_SYMBOLS.replace(text, " "), " ").trim()

private fun parseSegment(raw: String): Phrase? {
    var s = raw.trim()
    if (s.isEmpty()) return null

    // 괄호 속 도로명은 문장 앞쪽 "X에서"로 옮기고, 도로명이 아닌 괄호는 버린다.
    val roads = mutableListOf<String>()
    s = PAREN.replace(s) { m ->
        val inner = m.groupValues[1].trim()
        if (inner.isNotEmpty() && ROAD_NAME.containsMatchIn(inner)) roads += inner
        " "
    }.trim()

    var symbol: Char? = null
    if (s.isNotEmpty() && s[0] in HUD_SYMBOLS) {
        symbol = s[0]
        s = s.substring(1).trim()
    }
    var tag: String? = null
    TAG_PREFIX.find(s)?.let {
        tag = it.groupValues[1].trim()
        s = s.substring(it.range.last + 1).trim()
    }

    // "50m 앞" / "지금" / 선두 "40m"
    var dist: String? = null
    DIST_AHEAD.find(s)?.let {
        dist = spokenDistance(it.groupValues[1], it.groupValues[2])
        s = s.removeRange(it.range).trim()
    }
    s = NOW_SUFFIX.replace(s, "")
    if (dist == null) {
        DIST_LEADING.find(s)?.let {
            dist = spokenDistance(it.groupValues[1], it.groupValues[2])
            s = s.substring(it.range.last + 1).trim()
        }
    }
    s = tidy(s)
    val transitTag = tag == "버스" || tag == "지하철"
    val key = listOfNotNull(tag, s.ifBlank { null }).joinToString(" ")

    if (tag == "이탈" || key.contains("이탈") || key.contains("벗어났")) {
        return Phrase(Kind.OFF_ROUTE, GuidancePhrases.OFF_ROUTE)
    }
    if (symbol == '◎' || (!transitTag && key.contains("도착"))) {
        return Phrase(Kind.ARRIVAL, "목적지에 도착했습니다", dist)
    }

    TURN.find(key)?.let { m ->
        val clock = m.groupValues[1]
        val kind = m.groupValues[2].let { if (it.equals("U턴", ignoreCase = true)) "유턴" else it }
        val core = if (clock.isNotEmpty()) "${clock}시 방향 ${kind}하세요" else "${kind}하세요"
        return Phrase(Kind.TURN, core, dist)
    }
    if (s.isBlank() && tag == null) {
        return when (symbol) {
            '▶' -> Phrase(Kind.TURN, "우회전하세요", dist)
            '◀' -> Phrase(Kind.TURN, "좌회전하세요", dist)
            '▼' -> Phrase(Kind.TURN, "유턴하세요", dist)
            '▲' -> if (dist != null) Phrase(Kind.DIST_STRAIGHT, "직진", dist) else Phrase(Kind.STRAIGHT, "직진하세요")
            else -> if (dist != null) Phrase(Kind.DIST_STRAIGHT, "직진", dist) else null
        }
    }
    when {
        key.contains("횡단") -> return Phrase(Kind.FACILITY, "횡단보도를 건너세요", dist)
        key.contains("육교") -> return Phrase(Kind.FACILITY, "육교를 건너세요", dist)
        key.contains("지하") && !transitTag -> return Phrase(Kind.FACILITY, "지하보도를 이용하세요", dist)
        key.contains("계단") -> return Phrase(Kind.FACILITY, "계단을 이용하세요", dist)
        key.contains("승강기") || key.contains("엘리베이터") -> return Phrase(Kind.FACILITY, "승강기를 이용하세요", dist)
    }
    if (!transitTag && roads.isEmpty()) {
        when (s) {
            "직진" -> return Phrase(Kind.STRAIGHT, "직진하세요", dist)
            "이동" -> return Phrase(Kind.MOVE, "이동하세요", dist)
            "출발" -> return Phrase(Kind.DEPART, "출발하세요", dist)
        }
    }

    // 자유 문장(카카오 guidance 등): 단위/종결 어미 정리 + 도로명 앞배치
    var body = spellUnits(s)
    if (transitTag) body = listOf(tag, body).filter { !it.isNullOrBlank() }.joinToString(" ")
    if (body.isBlank()) return null
    if (!(body.endsWith("요") || body.endsWith("다")) && VERB_STEM.containsMatchIn(body)) {
        body += "하세요"
    }
    val road = roads.firstOrNull()
    val core = if (road != null) "${road}에서 $body" else body
    // 버스/지하철 승하차는 "N미터 앞 버스 100번 승차하세요" 형식 (직진 후 X 아님)
    return Phrase(if (transitTag) Kind.FACILITY else Kind.FREE, core, dist)
}

private fun attach(dist: String, p: Phrase): String = when (p.kind) {
    Kind.TURN -> "$dist 앞에서 ${p.core}"
    Kind.FACILITY -> "$dist 앞 ${p.core}"
    Kind.STRAIGHT, Kind.MOVE -> "$dist ${p.core}"
    Kind.ARRIVAL -> "$dist 앞이 목적지입니다"
    Kind.FREE -> "$dist 직진 후 ${p.core}"
    Kind.DIST_STRAIGHT -> "$dist 직진하세요"
    Kind.DEPART, Kind.OFF_ROUTE -> p.core
}

/**
 * HUD 스타일 문자열(여러 구간은 "→"로 연결)을 자연스러운 한국어 안내 문장으로 변환한다.
 * 빈 입력이나 기호만 있는 입력은 빈 문자열을 반환한다.
 */
fun buildNaturalKoreanSpeech(text: String): String {
    val phrases = text.split("→", "->").mapNotNull { parseSegment(it) }
    if (phrases.isEmpty()) return ""

    val sentences = mutableListOf<String>()
    var i = 0
    while (i < phrases.size) {
        val p = phrases[i]
        val next = phrases.getOrNull(i + 1)
        val body: String
        if (p.kind == Kind.DIST_STRAIGHT && next != null && p.dist != null) {
            body = attach(p.dist, next)
            i += 2
        } else {
            body = when {
                p.kind == Kind.ARRIVAL && p.dist == null -> p.core
                p.dist != null -> attach(p.dist, p)
                else -> p.core
            }
            i += 1
        }
        sentences += if (sentences.isEmpty()) body else if (body == "목적지에 도착했습니다") "이후 목적지에 도착합니다" else "이어서 $body"
    }
    return sentences.joinToString(" ") { if (it.endsWith(".")) it else "$it." }
}

/** 접근 카운트다운 음성: 남은 거리 + 다음 안내 라벨 */
fun buildApproachSpeech(distanceMeters: Int, label: String): String =
    buildNaturalKoreanSpeech("▲ ${distanceMeters}m → ${label.trim()}")

/** 회전 직후 음성: 다음 안내를 이어서 알려 준다 */
fun buildAfterTurnSpeech(nextDistanceMeters: Int, nextLabel: String): String {
    val core = buildApproachSpeech(nextDistanceMeters, nextLabel)
    return if (core.isBlank()) "" else "이어서 $core"
}
