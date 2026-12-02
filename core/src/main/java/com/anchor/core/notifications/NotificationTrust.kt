// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.anchor.core.notifications

/**
 * How much Mine should believe a notification before it suggests anything from it. Nothing from
 * a notification ever becomes an item on its own: suggestions go to the Inbox as proposals. This
 * check decides whether they are even proposed, so spam, phishing, promos and forwarded
 * "messages" can't fill memory with things the user never said.
 *
 * It is a deterministic score, not an AI call: notification text is untrusted data, never
 * instructions, and never reaches a model from here.
 *
 * Signals that lower trust: links and shorteners, prize/lottery/KYC/OTP/verification wording,
 * urgency pressure ("account blocked", "expires today", "act now"), money requests, a raw
 * phone number or short code as sender, shouting, emoji walls, very long marketing copy, and
 * promo/system categories. Signals that raise it: a real conversation (messaging style with a
 * named sender), first/second person phrasing, and a concrete time.
 */
object NotificationTrust {
    data class Verdict(val score: Int, val reasons: List<String>) {
        /** Worth proposing to the Inbox. */
        val trusted: Boolean get() = score >= THRESHOLD
    }

    const val THRESHOLD = 55

    private val LINK = Regex("""(?i)\b(?:https?://|www\.)\S+|\b(?:bit\.ly|tinyurl|t\.co|goo\.gl|cutt\.ly|rb\.gy|is\.gd|wa\.me)/\S*""")
    private val SCAM = Regex(
        """(?i)\b(?:lottery|jackpot|you(?:'ve| have)? won|winner|prize|reward points?|cashback|free gift|claim (?:now|your)|""" +
            """kyc|verify your|account (?:is )?(?:blocked|suspended|locked|on hold)|update your (?:pan|aadhaar|kyc|details)|""" +
            """otp|one[- ]time password|verification code|login code|security code|do not share|""" +
            """loan approved|pre-?approved|credit limit|investment|crypto|double your|work from home|earn (?:rs|₹|\$)|""" +
            """click (?:here|the link|below)|limited time|offer ends|sale|% off|discount|coupon|subscribe)\b"""
    )
    private val URGENCY = Regex("""(?i)\b(?:urgent(?:ly)?|immediately|act now|final (?:notice|warning)|within 24 ?h(?:ours)?|expires? today|last chance|asap!!)\b""")
    private val MONEY_ASK = Regex("""(?i)\b(?:send|transfer|pay|deposit)\b[^.!?]{0,20}\b(?:rs\.?|₹|inr|\$|usd|upi|gpay|paytm|money)\b""")
    private val PHONE_LIKE = Regex("""^[+()\d\s-]{6,}$""")
    private val SHORT_CODE = Regex("""^(?:[A-Z]{2}-)?[A-Z0-9]{5,9}$""")
    private val PERSONAL = Regex("""(?i)\b(?:i'?ll|i will|i'?m|can you|could you|let'?s|we'?re|see you|call me|meet|tomorrow|tonight|today)\b""")
    private val EMOJI = Regex("""[\x{1F300}-\x{1FAFF}\x{2600}-\x{27BF}]""")
    private val PROMO_CATEGORIES = setOf("promo", "recommendation", "social", "sys", "service", "status", "err", "progress", "transport")

    fun evaluate(n: IncomingNotification): Verdict {
        var score = 60
        val why = mutableListOf<String>()
        val body = listOfNotNull(n.title, n.body).joinToString(" ")
        val sender = (n.sender ?: n.title)?.trim().orEmpty()

        if (LINK.containsMatchIn(body)) { score -= 25; why += "has a link" }
        if (SCAM.containsMatchIn(body)) { score -= 35; why += "reads like a promo or scam" }
        if (URGENCY.containsMatchIn(body)) { score -= 15; why += "pushes urgency" }
        if (MONEY_ASK.containsMatchIn(body)) { score -= 25; why += "asks for money" }
        if (sender.isNotEmpty() && (PHONE_LIKE.matches(sender) || SHORT_CODE.matches(sender))) { score -= 15; why += "from a number or short code" }
        val letters = body.filter { it.isLetter() }
        if (letters.length >= 20 && letters.count { it.isUpperCase() } > letters.length * 0.6) { score -= 10; why += "shouting" }
        if (EMOJI.findAll(body).count() >= 5) { score -= 10; why += "emoji-heavy" }
        if (body.length > 600) { score -= 10; why += "long broadcast text" }
        if (n.category in PROMO_CATEGORIES) { score -= 20; why += "promo or system notification" }

        if (n.isMessaging && n.sender != null && !PHONE_LIKE.matches(n.sender)) { score += 15; why += "a conversation with ${n.sender}" }
        if (n.isGroupConversation) { score -= 5 }
        if (PERSONAL.containsMatchIn(body)) { score += 10 }
        if (NotificationSuggestions.timeSpan(body) != null) { score += 5 }

        return Verdict(score.coerceIn(0, 100), why)
    }

    /** Codes must never be stored or read back, whatever their score. */
    fun isSecretCode(n: IncomingNotification): Boolean {
        val body = listOfNotNull(n.title, n.body).joinToString(" ")
        return Regex("""(?i)\b(?:otp|one[- ]time password|verification code|login code|security code|passcode)\b""").containsMatchIn(body) ||
            Regex("""\b\d{4,8}\b.*\b(?:is your|code)\b""", RegexOption.IGNORE_CASE).containsMatchIn(body)
    }
}
