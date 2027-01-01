package com.hisbaan.notiq.core

/**
 * Finds a one-time code in a message. Precision over recall: a wrong code pasted into a field
 * is worse than none, so text with no code keyword (code, OTP, verification, ...) yields
 * nothing, a candidate far from every keyword is ignored, and marketing ("use code SAVE20 at
 * checkout") is rejected unless something says it's a one-time code.
 */
object OtpExtractor {
    fun extract(message: String): String? {
        // Even an alphanumeric code needs a digit.
        if (message.none { it.isDigit() }) return null
        val text = clean(message)
        val keywords = keywords(text)
        if (keywords.isEmpty()) return null
        if (MARKETING.containsMatchIn(text) && !STRONG.containsMatchIn(text)) return null
        // Both matches and keywords are in reading order. The nearest keyword can only
        // move forward. Keep the earlier keyword and candidate when scores tie.
        var nearest = 0
        var best: MatchResult? = null
        var bestScore = Int.MIN_VALUE
        for (match in CANDIDATE.findAll(text)) {
            val range = match.range
            while (nearest < keywords.lastIndex && distance(keywords[nearest + 1], range) < distance(keywords[nearest], range)) {
                nearest++
            }
            val score = score(text, match, keywords[nearest]) ?: continue
            if (score > bestScore) {
                bestScore = score
                best = match
            }
        }
        return best?.let(::normalize)
    }

    private fun keywords(text: String): List<IntRange> =
        KEYWORD.findAll(text)
            .filterNot { it.value.lowercase() in NOT_CODE_WORDS }
            .filterNot { NOT_CODE_BEFORE.containsMatchIn(before(text, it.range.first)) }
            .map { it.range }
            .toList()

    /** Higher is better; null rejects the candidate. */
    private fun score(text: String, match: MatchResult, nearest: IntRange): Int? {
        val distance = distance(nearest, match.range)
        if (distance > MAX_DISTANCE) return null

        val code = match.groupValues[1]
        val digitsOnly = code.all { it.isDigit() || it == ' ' || it == '-' }
        if (!digitsOnly && (code.none { it.isDigit() } || code.none { it.isLetter() })) return null
        val before = before(text, match.range.first)
        // "Order number 482913", "Invoice no. 482913", "Booking reference: 4829AB".
        if (LABELLED.containsMatchIn(before)) return null
        // A US zip code after the state, in an address (email footers).
        if (digitsOnly && code.length == 5 && ZIP_STATE.containsMatchIn(before)) return null

        var score = 100 - distance
        // "code: 123456" / "code is 123456" is the most common shape.
        if (nearest.last < match.range.first) score += 10
        if (!digitsOnly) score -= 30
        if (digitsOnly && code.length == 4 && YEAR.matches(code)) score -= 50
        return score
    }

    /** Up to [LOOK_BEHIND] chars before [index]: enough for the words labelling what follows. */
    private fun before(text: String, index: Int): String = text.substring((index - LOOK_BEHIND).coerceAtLeast(0), index)

    /**
     * HTML email turned into text: non-breaking and other fixed spaces between digit groups, and
     * zero-width characters (preview text padding, soft hyphens) anywhere, even inside a code.
     */
    private fun clean(text: String): String =
        if (text.all { it < '\u00A0' }) text else text.replace(INVISIBLE, "").replace(FIXED_SPACE, " ")

    private fun distance(keyword: IntRange, candidate: IntRange): Int = when {
        keyword.last < candidate.first -> candidate.first - keyword.last - 1
        candidate.last < keyword.first -> keyword.first - candidate.last - 1
        else -> 0
    }

    /** "482-913" and "482 913" → "482913"; a "G-" style prefix is dropped by the regex group. */
    private fun normalize(match: MatchResult): String = match.groupValues[1].filterNot { it == ' ' || it == '-' }

    private const val MAX_DISTANCE = 80
    private const val LOOK_BEHIND = 40

    private val INVISIBLE = Regex("[\u200B-\u200D\u2060\uFEFF\u034F\u00AD]")
    private val FIXED_SPACE = Regex("[\u00A0\u2007\u202F]")

    private val LABELLED = Regex(
        """(?i)\b(?:order|invoice|receipt|reference|ref|booking|reservation|ticket|tracking|account|acct|member(?:ship)?|""" +
            """customer|case|transaction|confirmation)\s*(?:number|no\.?|#|id)?\s*[:#]?\s*$""",
    )
    private val ZIP_STATE = Regex("""\b[A-Z]{2}\s$""")

    // Start variable-length runs only once. Retrying at each letter or digit makes long
    // unbroken strings quadratic, both here and in the percentage check in MARKETING.
    private val KEYWORD = Regex(
        """(?i)\b(?:otp|pin|2fa|mfa|tan|passcode|log[- ]?in|sign[- ]?in|one[- ]time)\b""" +
            """|verif\p{L}*|authenti\p{L}*|(?<!\p{L})\p{L}*codes?\b|c[óo]digo|token""",
    )

    /** Words the keyword regex catches that aren't about one-time codes. */
    private val NOT_CODE_WORDS = setOf("barcode", "decode", "encode", "promocode", "zipcode", "postcode", "qrcode")

    /** "promo code", "zip code", ...: the word right before a keyword. */
    private val NOT_CODE_BEFORE = Regex("""(?i)\b(?:promo|promotional|coupon|discount|referral|zip|postal|area|gift|voucher|qr|source)[\s-]*$""")

    /**
     * A 4-8 digit number, a 3+3 or 4+4 digit group ("482 913", "4829-1300"), or a 4-8 character
     * upper-case alphanumeric, optionally after a short prefix ("G-482913"). It must stand alone:
     * not part of an amount, phone number, time, date, decimal, order number (#) or longer number.
     */
    private val CANDIDATE = Regex(
        """(?<![\p{L}\p{N}$€£¥₹#@+/.:,(\-])(?<!\p{N} )(?:[A-Z]{1,3}-)?""" +
            """(\d{3}[ \-]\d{3}|\d{4}[ \-]\d{4}|\d{4,8}|[A-Z0-9]{4,8})""" +
            """(?![\p{L}\p{N}%]|[.,:/\-]\p{N}| \p{N})""",
    )

    /** Says it's an authentication code, beyond the word "code". */
    private val STRONG = Regex(
        // Not "sign in": nearly every email has a "sign in to your account" link.
        """(?i)\b(?:otp|2fa|mfa|one[- ]time|passcode|verif\p{L}*|authenti\p{L}*|security code|(?:do not|don'?t|never) share)""",
    )

    /** Promotions, which also say "code". */
    private val MARKETING = Regex(
        """(?i)(?<!\d)\d+\s?% off|\b(?:sale|coupon|checkout|shop|deals?|discount|offer|promo\p{L}*)\b|\bsave \$?\d""",
    )

    private val YEAR = Regex("""(?:19|20)\d\d""")
}
