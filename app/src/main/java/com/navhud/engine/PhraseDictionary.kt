package com.navhud.engine

import java.util.Locale

data class Parsed(
    val command: Command? = null,
    val status: NavStatus? = null,
    val roundDir: RoundDir = RoundDir.UNKNOWN,
    val exitNumber: Int? = null,
    val distanceM: Int? = null,
    val confidence: Float = 0.9f,
    val roadName: String? = null,
    val heading: String? = null
)

/**
 * Multilingual (fa, en, ar, tr, ru, az) phrase dictionary and semantic normalizer.
 * To extend: add words to the alternations below; patterns are folded with the same
 * normalization as the input text, so Arabic/Persian letter variants match automatically.
 */
object PhraseDictionary {

    /** Letter/digit folding shared by input text and patterns. */
    fun fold(s: String): String {
        val sb = StringBuilder(s.length)
        for (ch in s) {
            when (ch) {
                'ي', 'ى' -> sb.append('ی')
                'ك' -> sb.append('ک')
                'ة' -> sb.append('ه')
                'أ', 'إ', 'آ', 'ٱ' -> sb.append('ا')
                'ؤ' -> sb.append('و')
                'ё' -> sb.append('е')
                '\u200c', '\u00a0' -> sb.append(' ')
                '\u200d', '\u200e', '\u200f', '\u0640', '\u0307' -> {}
                in '\u064b'..'\u065f', '\u0670' -> {}
                in '٠'..'٩' -> sb.append('0' + (ch - '٠'))
                in '۰'..'۹' -> sb.append('0' + (ch - '۰'))
                '٫' -> sb.append('.')
                '٬' -> {}
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    fun normalize(raw: String): String =
        fold(raw.lowercase(Locale.ROOT)).replace(Regex("\\s+"), " ").trim()

    private fun rx(p: String) = Regex(fold(p))
    private const val B = "(?<![\\p{L}])"
    private const val E = "(?![\\p{L}])"

    // ---- status phrases -------------------------------------------------------------------
    private val ENDED = rx(
        "you have arrived|you've arrived|you.ve arrived|arrived at|navigation (has )?(ended|finished)|route (ended|finished|complete)|" +
        "مسیریابی (پایان|متوقف|تمام)|به مقصد رسید|پایان مسیر|وصلت|لقد وصلت|انتهت الملاحه|انتهى التوجيه|" +
        "vardınız|vardiniz|navigasyon (sona erdi|durduruldu|bitti)|rota tamamlandı|" +
        "вы прибыли|навигация (завершена|остановлена)|маршрут завершен|" +
        "çatdınız|catdiniz|naviqasiya (dayandırıldı|bitdi|başa çatdı)"
    )
    private val STOPPED = rx("navigation (has )?stopped|navigation cancelled|route cancelled|مسیریابی متوقف شد|ناوبری متوقف شد|مسیریابی لغو شد|مسیریابی را متوقف کردید")
    private val GPS_NAME = rx("gps|جی ?پی ?اس|جي بي اس")
    private val GPS_WORD = rx(
        "lost|weak|unavailable|no signal|searching|signal|not found|قطع|ضعیف|ضعيف|فقد|اشاره|سیگنال|جستجو|kayb|zayıf|zayif|sinyal|aran|" +
        "потер|слаб|сигнал|поиск|itir|zəif|siqnal|axtar"
    )
    private val REROUTE = rx(
        "re-?routing|recalculat|finding (a )?(new )?route|calculating route|مسیریابی مجدد|مسیر جدید|در حال محاسبه|مسیر را دوباره|" +
        "إعادة (حساب|توجيه)|اعاده (حساب|توجیه)|yeniden (hesapl|yönlendir|yonlendir)|перестра|пересчит|yenidən (hesab|marşrut)"
    )

    // ---- sides ---------------------------------------------------------------------------
    private val LEFT = rx("$B(?:left|چپ|یسار|لیسار|الیسار|یسارا|sol|sola|soldan|soldaki|лев\\p{L}*|налево|влево)$E")
    private val RIGHT = rx("$B(?:right|راست|یمین|لیمین|الیمین|یمینا|sağ|sağa|sağdan|sağdaki|saga|sag|прав\\p{L}*|направо|вправо)$E")

    // ---- maneuver families ---------------------------------------------------------------
    private val ROUNDABOUT = rx(
        "roundabout|rotary|traffic circle|رندآباوت|دور میدان|میدان خارج|میدان.{0,20}خروجی|خروجی.{0,20}میدان|دوار|دوّار|" +
        "döner kavşak|dönel kavşak|doner kavsak|кругов|кольц|dairəvi|dairevi|dairəvi hərəkət"
    )
    private val RB_EXIT_WORD = rx("exit|leave|çık|çik|çıx|съезд|выезд|выедите|съедьте|خروج|خارج|مخرج|اخرج")
    private val ORDINAL = listOf(
        rx("1st|first|اول|birinci|перв|الاول|الأول") to 1,
        rx("2nd|second|دوم|ikinci|втор|الثانی|الثاني") to 2,
        rx("3rd|third|سوم|üçüncü|ucuncu|трет|الثالث") to 3,
        rx("4th|fourth|چهارم|dördüncü|dorduncu|четв|الرابع") to 4,
        rx("5th|fifth|پنجم|beşinci|besinci|пят|الخامس") to 5,
        rx("6th|sixth|ششم|altıncı|шест|السادس") to 6
    )
    private val EXIT_NUM_A = rx("(\\d+)\\s*(?:st|nd|rd|th|\\.|-?[йяыо]\\p{L}*|nci|inci|ıncı|uncu|üncü|\\p{L}{0,3})?\\s*(?:exit|çıkış|çikis|съезд|выезд|خروجی|مخرج|çıxış)")
    private val EXIT_NUM_B = rx("(?:exit|خروجی|خروج|مخرج|çıkış|çikis|съезд|çıxış)\\s*(?:number|no|شماره|رقم|№|#)?\\s*(\\d+)")

    private val UTURN = rx(
        "(?<![\\p{L}])u[- ]?turn|make a u|دور بزن|دوربرگردان|دور برگردان|دور زدن|یو ?ترن|دوران كامل|دوران کامل|دوران للخلف|استدر للخلف|يو ?تيرن|ارجع للخلف|انعطاف کامل|" +
        "u dönüşü|u donusu|u dönüş|geri dön|ters yön|разворот|развернит|u-образн|geri qayıt|u dönüşü edin"
    )
    private val SLIGHT = rx(
        "slight|bear |keep |fork|ramp|take the (left|right)|(left|right) exit|easy |کمی|اندکی|ملایم|بمانید|نگه دارید|خروجی (چپ|راست)|رمپ|" +
        "قلیلا|طفیف|(?<![\\p{L}])ابق(?![\\p{L}])|مخرج (ال)?(یسار|یمین)|hafif|solda kal|sağda kal|sagda kal|sol çıkış|sağ çıkış|" +
        "плавн|держитесь|левее|правее|слегка|yüngül|azca|tərəfdə qal|sol çıxış|sağ çıxış"
    )
    private val TURN_VERB = rx(
        "turn|make a|take|head|go |بپیچ|بچرخ|بروید|انعطف|انحرف|اتجه|поверн|свернит|сверн|поезжай|sapın|sapin|dön|gidin|çevrilin|burul|dönün"
    )
    private val STRAIGHT_STRONG = rx("straight|مستقیم|مباشره|للامام|الی الامام|düz|прямо|dəz")
    private val STRAIGHT_WEAK = rx("continue|keep going|proceed|head on|ادامه|استمر|devam|davam|продолжайте|дальше")

    private val DIST = Regex(
        fold("(\\d+(?:[.,]\\d+)?)\\s*(km|kilometers?|kilometres?|کیلو ?متر|کم|км|километр\\p{L}*|mi|miles?|مایل|ft|feet|foot|m|meters?|metres?|متر|م|м|метр\\p{L}*|metr\\p{L}*)(?![\\p{L}])")
    )

    // ---- public API ----------------------------------------------------------------------

    fun extractDistance(t: String): Int? {
        val m = DIST.find(t) ?: return null
        val num = m.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return null
        val u = m.groupValues[2]
        val mul = when {
            u.startsWith("km") || u.startsWith("kilo") || u.startsWith("کیلو") || u == "کم" || u.startsWith("км") || u.startsWith("километр") -> 1000.0
            u == "mi" || u.startsWith("mile") || u == "مایل" -> 1609.34
            u == "ft" || u == "feet" || u == "foot" -> 0.3048
            else -> 1.0
        }
        return (num * mul).toInt()
    }

    private fun firstSide(t: String): RoundDir? {
        val leftMatches = LEFT.findAll(t).toList()
        val rightMatches = RIGHT.findAll(t).toList()
        val left = leftMatches.lastOrNull()?.range?.first ?: Int.MIN_VALUE
        val right = rightMatches.lastOrNull()?.range?.first ?: Int.MIN_VALUE
        return when {
            left == Int.MIN_VALUE && right == Int.MIN_VALUE -> null
            left > right -> RoundDir.LEFT
            else -> RoundDir.RIGHT
        }
    }

    private fun exitNumber(t: String): Int? {
        EXIT_NUM_A.find(t)?.groupValues?.get(1)?.toIntOrNull()?.let { return it }
        EXIT_NUM_B.find(t)?.groupValues?.get(1)?.toIntOrNull()?.let { return it }
        if (RB_EXIT_WORD.containsMatchIn(t)) for ((r, n) in ORDINAL) if (r.containsMatchIn(t)) return n
        return null
    }

    /** Parse one piece of text. Returns null when it contains no navigation meaning. */
    fun parse(raw: String): Parsed? {
        val t = normalize(raw)
        if (t.isEmpty()) return null
        val dist = extractDistance(t)

        if (ENDED.containsMatchIn(t)) return Parsed(status = NavStatus.ENDED, confidence = 0.85f)
        if (STOPPED.containsMatchIn(t)) return Parsed(status = NavStatus.APP_CLOSED, confidence = 0.85f)
        if (GPS_NAME.containsMatchIn(t) && GPS_WORD.containsMatchIn(t)) return Parsed(status = NavStatus.GPS_LOST, confidence = 0.8f)
        if (REROUTE.containsMatchIn(t)) return Parsed(status = NavStatus.NO_INSTRUCTION, confidence = 0.7f)

        val side = firstSide(t)

        if (ROUNDABOUT.containsMatchIn(t)) {
            val n = exitNumber(t)
            val exitWord = RB_EXIT_WORD.containsMatchIn(t)
            val dir = when {
                STRAIGHT_STRONG.containsMatchIn(t) -> RoundDir.STRAIGHT
                side != null -> side
                else -> RoundDir.UNKNOWN
            }
            val cmd = if (exitWord && n == null) Command.ROUNDABOUT_EXIT else Command.ROUNDABOUT_ENTER
            return Parsed(cmd, roundDir = dir, exitNumber = n, distanceM = dist, confidence = 0.9f)
        }

        if (UTURN.containsMatchIn(t)) {
            return if (side == RoundDir.RIGHT) Parsed(Command.UTURN_RIGHT, distanceM = dist, confidence = 0.9f)
            else if (side == RoundDir.LEFT) Parsed(Command.UTURN_LEFT, distanceM = dist, confidence = 0.9f)
            // No side given: right-hand traffic assumed (U-turn to the left), confidence lowered.
            else Parsed(Command.UTURN_LEFT, distanceM = dist, confidence = 0.7f)
        }

        val straightIdx = STRAIGHT_STRONG.find(t)?.range?.first ?: -1
        val sideIdx = if (side == null) -1 else minOf(
            LEFT.find(t)?.range?.first ?: Int.MAX_VALUE, RIGHT.find(t)?.range?.first ?: Int.MAX_VALUE)
        if (straightIdx != -1 && (sideIdx == -1 || straightIdx < sideIdx))
            return Parsed(Command.STRAIGHT, distanceM = dist, confidence = 0.9f)

        if (side != null) {
            val left = side == RoundDir.LEFT
            return if (SLIGHT.containsMatchIn(t))
                Parsed(if (left) Command.SLIGHT_LEFT else Command.SLIGHT_RIGHT, distanceM = dist, confidence = 0.85f)
            else Parsed(
                if (left) Command.LEFT else Command.RIGHT, distanceM = dist,
                confidence = if (TURN_VERB.containsMatchIn(t)) 0.9f else 0.65f
            )
        }

        if (STRAIGHT_WEAK.containsMatchIn(t)) return Parsed(Command.STRAIGHT, distanceM = dist, confidence = 0.6f)

        if (t.length <= 24) glyph(t)?.let { return Parsed(it, distanceM = dist, confidence = 0.55f) }
        return null
    }

    private fun glyph(t: String): Command? = when {
        t.any { it in "←⬅↰⇦" } -> Command.LEFT
        t.any { it in "→➡↱⇨" } -> Command.RIGHT
        t.any { it in "↖" } -> Command.SLIGHT_LEFT
        t.any { it in "↗" } -> Command.SLIGHT_RIGHT
        t.any { it in "↑⬆⇧" } -> Command.STRAIGHT
        else -> null
    }
}

/** Combines several text fragments of one screen/notification into a single parse result. */
object TextAnalyzer {
    private val headingPattern = Regex(
        "(?i)(north[- ]?east|north[- ]?west|south[- ]?east|south[- ]?west|north|south|east|west|شمال\\s*شرقی|شمال\\s*غربی|جنوب\\s*شرقی|جنوب\\s*غربی|شمال|جنوب|شرق|غرب|شمالی|جنوبی|شرقی|غربی)"
    )
    private val englishRoadPattern = Regex(
        "(?i)\\b(?:onto|via|follow)\\s+([^,;.!؟]{2,60}?)(?:\\s+(?:for|then|after|turn|continue|keep|head|go|bis|dann)\\b|$)"
    )
    private val persianRoadPattern = Regex(
        "(?i)(?:(?:به|وارد|در مسیر|در)\\s+)?((?:خیابان|بلوار|بزرگراه|اتوبان|جاده|کوچه|آزادراه|میدان|کمربندی)\\s+[^،؛,.!؟]{1,45})"
    )
    private val internationalRoadSuffix = Regex(
        "(?i)([\\p{L}\\p{N}][\\p{L}\\p{N} .'-]{0,42}(?:straße|strasse|str\\.?|weg|allee|platz|ring|gasse|chaussee|road|street|st\\.?|avenue|ave\\.?|boulevard|blvd\\.?|highway|hwy|autobahn))"
    )
    private val routeNumberPattern = Regex("(?i)^\\s*((?:A|B|L|K|S|M)\\s?\\d{1,4})\\s*$")
    private val commandNoise = Regex(
        "(?i)\\s+(?:turn|continue|keep|head|go|then|after|for|in|بپیچ(?:ید)?|ادامه دهید|حرکت کنید|برگردید|وارد شوید|سپس|بعد از).*$"
    )

    private fun extractHeading(text: String): String? =
        headingPattern.find(text)?.value?.trim()

    private fun extractRoad(text: String): String? {
        val fa = persianRoadPattern.find(text)?.groupValues?.getOrNull(1)?.trim()
        if (!fa.isNullOrBlank()) {
            val cleaned = fa.replace(commandNoise, "").trim()
            return cleaned.takeIf { it.length in 4..55 }
        }

        val en = englishRoadPattern.find(text)?.groupValues?.getOrNull(1)?.trim()
        if (!en.isNullOrBlank()) {
            val cleaned = en.replace(commandNoise, "").trim()
            if (cleaned.length in 2..60) return cleaned
        }

        val suffix = internationalRoadSuffix.find(text)?.groupValues?.getOrNull(1)?.trim()
        if (!suffix.isNullOrBlank()) {
            val cleaned = suffix.replace(commandNoise, "").trim()
            if (cleaned.length in 3..55) return cleaned
        }

        return routeNumberPattern.find(text)?.groupValues?.getOrNull(1)?.trim()
    }

    fun extractRoadName(lines: List<String>): String? {
        for (line in lines) {
            val road = extractRoad(line)
            if (!road.isNullOrBlank()) return road
        }
        return null
    }

    /**
     * Non-Google navigation apps often split the road label across accessibility nodes.
     * Prefer a Persian road label assembled from neighboring fragments and avoid choosing
     * an unrelated Latin OCR fragment before the Persian street name.
     */
    fun extractRoadNameForOtherApps(lines: List<String>): String? {
        val useful = lines.map { it.trim() }.filter { it.isNotEmpty() }
        if (useful.isEmpty()) return null

        val candidates = ArrayList<String>()
        for (line in useful) {
            persianRoadPattern.findAll(line).forEach {
                val value = it.groupValues.getOrNull(1)?.trim()
                if (!value.isNullOrBlank()) candidates.add(value)
            }
        }

        for (index in 0 until useful.size - 1) {
            val joined = useful[index] + " " + useful[index + 1]
            persianRoadPattern.findAll(joined).forEach {
                val value = it.groupValues.getOrNull(1)?.trim()
                if (!value.isNullOrBlank()) candidates.add(value)
            }
        }

        val merged = useful.joinToString(" ")
        persianRoadPattern.findAll(merged).forEach {
            val value = it.groupValues.getOrNull(1)?.trim()
            if (!value.isNullOrBlank()) candidates.add(value)
        }

        val bestPersian = candidates
            .map { it.replace(commandNoise, "").trim().trim(',', '.', '،', '؛') }
            .filter { it.length in 4..55 && it.any { ch -> ch in 'ا'..'ی' || ch in 'ء'..'ئ' } }
            .distinct()
            .sortedBy { it.length }
            .firstOrNull()

        if (!bestPersian.isNullOrBlank()) return bestPersian

        // Keep route identifiers, but do not promote uncertain Latin OCR fragments to road names.
        for (line in useful) {
            routeNumberPattern.find(line)?.groupValues?.getOrNull(1)?.let { return it.trim() }
        }
        return null
    }

    fun extractRoadNameFromBanner(lines: List<String>): String? {
        val ignored = listOf(
            "مسیریابی", "راهنمای مسیر", "ادامه دهید", "مستقیم", "به چپ",
            "به راست", "بپیچید", "دوربرگردان", "خروجی", "به مقصد",
            "در حال", "بعد از", "کیلومتر", "متر", "سرعت", "ترافیک",
            "محدودیت", "رسیدید", "رسیده اید", "شروع کنید", "نقشه", "نشان", "بلد", "جستجو", "منو", "موقعیت"
        )
        val candidates = lines.map { it.trim().trim(',', '.', '،', '؛', ':') }
            .filter { it.length in 4..55 }
            .filter { line -> line.any { it in 'ا'..'ی' || it in 'ء'..'ئ' } }
            .filter { line -> line.none { it.isDigit() } }
            .filter { line ->
                val normalized = PhraseDictionary.normalize(line)
                ignored.none { normalized.contains(PhraseDictionary.normalize(it)) }
            }
            .filter { line ->
                val words = line.split(Regex("\\s+")).filter { it.isNotBlank() }
                words.size >= 2 || line.length >= 6
            }
            .distinct()
        return candidates.maxByOrNull { it.length }
    }

    fun analyzeForOtherApps(lines: List<String>): Parsed? {
        val useful = lines.map { it.trim() }.filter { it.isNotEmpty() }
        if (useful.isEmpty()) return null

        val base = analyze(useful)
        val navigationContext = useful.any {
            PhraseDictionary.extractDistance(PhraseDictionary.normalize(it)) != null
        } || useful.any {
            val parsed = PhraseDictionary.parse(it)
            parsed != null && parsed.command != null && parsed.confidence > 0.55f
        }
        val candidates = ArrayList<Parsed>()
        for (line in useful) {
            PhraseDictionary.parse(line)?.let { if (it.command != null) candidates.add(it) }
        }

        // Balad may split one maneuver across several accessibility nodes.
        for (index in useful.indices) {
            for (windowSize in 2..4) {
                val end = index + windowSize
                if (end <= useful.size) {
                    PhraseDictionary.parse(useful.subList(index, end).joinToString(" "))?.let {
                        if (it.command != null) candidates.add(it)
                    }
                }
            }
        }

        PhraseDictionary.parse(useful.joinToString(" "))?.let {
            if (it.command != null) candidates.add(it)
        }

        // Some map controls expose only a directional glyph in their accessibility label.
        for (line in useful) {
            for (glyph in listOf("←", "⬅", "↰", "⇦", "→", "➡", "↱", "⇨", "↖", "↗", "↑", "⬆", "⇧")) {
                if (line.contains(glyph)) {
                    PhraseDictionary.parse(glyph)?.let { candidates.add(it) }
                }
            }
        }

        // Prefer the nearest upcoming maneuver; when distance is unavailable,
        // preserve screen reading order instead of selecting a later instruction.
        val maneuver = candidates
            .filter { it.confidence >= 0.45f }
            .filter { navigationContext || it.confidence > 0.55f }
            .minWithOrNull(compareBy<Parsed> { it.distanceM ?: Int.MAX_VALUE }
                .thenByDescending { it.confidence })

        val road = extractRoadNameForOtherApps(useful)
        if (base == null && maneuver == null && road == null) return null

        return Parsed(
            command = maneuver?.command ?: if (navigationContext || (base?.confidence ?: 0f) > 0.55f) base?.command else null,
            status = base?.status,
            roundDir = maneuver?.roundDir ?: base?.roundDir ?: RoundDir.UNKNOWN,
            exitNumber = maneuver?.exitNumber ?: base?.exitNumber,
            distanceM = maneuver?.distanceM ?: base?.distanceM,
            confidence = maneuver?.confidence ?: base?.confidence ?: 0.50f,
            roadName = road,
            heading = base?.heading
        )
    }

    fun analyze(lines: List<String>): Parsed? {
        val useful = lines.map { it.trim() }.filter { it.isNotEmpty() }
        if (useful.isEmpty()) return null

        val mergedText = useful.joinToString(" ")
        val road = extractRoadName(useful)
        val heading = extractHeading(mergedText)
        var status: Parsed? = null
        var minDist: Int? = null

        val commandCandidates = ArrayList<Parsed>()
        for (line in useful) {
            val parsed = PhraseDictionary.parse(line)
            if (parsed != null) {
                if (parsed.status != null && status == null) status = parsed
                if (parsed.command != null) commandCandidates.add(parsed)
                parsed.distanceM?.let { d ->
                    if (minDist == null || d < minDist!!) minDist = d
                }
            } else {
                PhraseDictionary.extractDistance(PhraseDictionary.normalize(line))?.let { d ->
                    if (minDist == null || d < minDist!!) minDist = d
                }
            }
        }

        // Join only neighboring fragments to recover split accessibility instructions.
        for (index in 0 until useful.size - 1) {
            val pair = PhraseDictionary.parse(useful[index] + " " + useful[index + 1])
            if (pair?.command != null) commandCandidates.add(pair)
        }

        val maneuver = commandCandidates
            .filter { it.confidence >= 0.55f }
            .sortedBy { it.confidence }
            .lastOrNull()

        if (status != null && status.status != NavStatus.NO_INSTRUCTION) return status
        if (maneuver == null && road == null && heading == null && status == null) return null

        return Parsed(
            command = maneuver?.command,
            status = status?.status,
            roundDir = maneuver?.roundDir ?: RoundDir.UNKNOWN,
            exitNumber = maneuver?.exitNumber,
            distanceM = maneuver?.distanceM ?: minDist,
            confidence = maneuver?.confidence ?: 0.55f,
            roadName = road,
            heading = heading
        )
    }
}
