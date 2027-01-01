package com.hisbaan.notiq.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OtpExtractorTest {
    private fun code(text: String) = OtpExtractor.extract(text)

    @Test
    fun `code after keyword`() {
        assertEquals("482913", code("Your verification code is 482913"))
        assertEquals("4829", code("Your Uber code: 4829. Never share this code."))
    }

    @Test
    fun `code before keyword`() {
        assertEquals("482913", code("482913 is your Instagram code. Don't share it."))
    }

    @Test
    fun `prefixed and grouped codes`() {
        assertEquals("482913", code("G-482913 is your Google verification code."))
        assertEquals("482913", code("Your code: 482-913"))
        assertEquals("482913", code("Your login code is 482 913"))
    }

    @Test
    fun `compound and non-English keywords`() {
        assertEquals("482913", code("Ihr Bestätigungscode lautet 482913"))
        assertEquals("482913", code("Tu código de verificación es 482913"))
        assertEquals("482913", code("Your passcodes: 482913"))
        assertNull(code("Your barcode is 482913"))
    }

    @Test
    fun `nearest keyword advances and ties prefer the earlier match`() {
        assertEquals("482913", code("Code for today: 123456. Login code 482913"))
        assertEquals("482913", code("Code 482913 code 123456"))
        assertEquals("482913", code("Code 482913. Code 123456"))
    }

    @Test
    fun `long unrelated runs do not hide a nearby code`() {
        assertNull(code("x".repeat(10_000) + " 482913"))
        assertEquals("482913", code("9".repeat(10_000) + " Verification code 482913"))
        assertNull(code("Use code 482913 for 15% off"))
    }

    @Test
    fun `alphanumeric code`() {
        assertEquals("AB12CD", code("Your one-time passcode is AB12CD. It expires in 10 minutes."))
    }

    @Test
    fun `ignores times dates phone numbers and origin-bound suffix`() {
        assertEquals("482913", code("Your code is 482913. It expires at 10:30 on 2026-10-25."))
        assertEquals(
            "48291355",
            code("Chase: Your one-time code is 48291355. Call 1-800-935-9935 if you didn't request it."),
        )
        assertEquals("482913", code("Your verification code is 482913\n\n@example.com #482913"))
    }

    @Test
    fun `year-like code still found when it is the only candidate`() {
        assertEquals("2025", code("Your code is 2025"))
    }

    @Test
    fun `no keyword, no code`() {
        assertNull(code("Meeting at 10:30 in room 4021"))
        assertNull(code("Your payment of 1500 was received"))
    }

    @Test
    fun `rejects order numbers, amounts, promo and zip codes`() {
        assertNull(code("Your order #482913 has shipped. Tracking code to follow."))
        assertNull(code("Use promo code SAVE20 for 20% off"))
        assertNull(code("Your zip code is 94107"))
        assertNull(code("Verification of your payment of $1234 is complete"))
    }

    @Test
    fun `rejects a phone number near a keyword`() {
        assertNull(code("Call me at 555 123 4567 about the code review"))
    }

    @Test
    fun `rejects numbers too long to be codes`() {
        assertNull(code("Your verification reference is 123456789012"))
    }

    @Test
    fun `real-world formats`() {
        assertEquals("017424", code("[Project Name Not Rendered in Test] verification code: 017424"))
        assertEquals("482913", code("<#> Your Amazon OTP is 482913. Do not share it with anyone. FA+9qCX9VSu"))
        assertEquals(
            "482913",
            code(
                "Your WhatsApp code: 482-913\nYou can also tap on this link to verify your phone: " +
                    "v.whatsapp.com/482913\nDon't share this code with others",
            ),
        )
        assertEquals("48291", code("Telegram code: 48291\n\nYou can also tap on this link to log in:\nhttps://t.me/login/48291"))
        assertEquals("482913", code("PayPal: Your security code is: 482913. Your code expires in 10 minutes. Please don't reply."))
        assertEquals("4X9KD", code("Your Steam Guard code is: 4X9KD"))
        assertEquals("482913", code("Your Apple Account code is: 482913. Don't share it with anyone.\n\n@apple.com #482913 %apple.com"))
        assertEquals("4829", code("Uber: Your Uber code: 4829. Never share this code. Reply STOP ALL to +1 415-237-0403 to unsubscribe."))
        assertEquals("482913", code("Use 482913 to verify your Discord account."))
        assertEquals("482913", code("RBC: Your one-time passcode is 482913. It expires in 5 minutes. Do not share."))
    }

    @Test
    fun `rejects marketing`() {
        assertNull(code("Use code 20OFF at checkout"))
        assertNull(code("Flash sale! Use code 2026 for free shipping"))
        assertNull(code("Save 15% with code WELCOME15 on your next order"))
    }

    @Test
    fun `Bambu Lab Gmail preview skips the numeric username`() {
        val preview = """
            Bambu Lab
            Your Bambu Lab verification code
            Account Verification
            Hi user_123456789,
            We received a request to verify your identity for your Bambu Lab account.
            To continue, please enter the verification code below:
        """.trimIndent()
        assertNull(code(preview))
        assertEquals("482913", code("$preview\n482913\nThis code is valid for 10 minutes. For your security, please do not share this code with"))
    }

    @Test
    fun `email bodies`() {
        assertEquals(
            "482913",
            code(
                "Your GitHub launch code\n[GitHub] Please verify your device\nHey hisbaan!\n" +
                    "A sign in attempt requires further verification because we did not recognize your device. " +
                    "To complete the sign in, enter the verification code on the unrecognized device.\n" +
                    "Device: Firefox on Android\nVerification code: 482913\n" +
                    "If you did not attempt to sign in to your account, your password may be compromised. " +
                    "Visit https://github.com/settings/security to create a new, strong password for your GitHub account.\n" +
                    "Thanks,\nThe GitHub Team\nGitHub, Inc. ・88 Colin P Kelly Jr Street・San Francisco, CA 94107",
            ),
        )
        assertEquals(
            "482913",
            code(
                "Amazon.com\nVerify your new Amazon account\nTo verify your email address, please use the following " +
                    "One Time Password (OTP):\n\n482913\n\nDo not share this OTP with anyone. Amazon takes your account " +
                    "security very seriously. Amazon Customer Service will never ask you to disclose or verify your " +
                    "Amazon password, OTP, credit card, or banking account number.\n© 2026 Amazon.com, Inc.",
            ),
        )
        assertEquals("482913", code("Epic Games\nYour verification code\nHello,\nHere is your verification code: 482913\nThis code expires in 30 minutes."))
    }

    @Test
    fun `invisible characters from html email`() {
        // Non-breaking space between groups, zero-width padding from a preview text hack.
        assertEquals("482913", code("Your sign-in code‌​͏ is 482 913."))
        assertEquals("482913", code("Verification code: 4829​13"))
    }

    @Test
    fun `rejects marketing that says sign in`() {
        assertNull(code("Black Friday deals start now!\nUse code SAVE20 at checkout.\nSign in to your account to see more."))
    }

    @Test
    fun `rejects labelled order and account numbers`() {
        assertNull(code("Thanks for your order!\nOrder number 482913\nSign in to your account to track your package or verify the delivery address."))
        assertNull(code("Invoice no. 482913 is ready. Log in to your account to view it and verify payment."))
        assertNull(code("Your booking reference: 4829AB. Verify your details when you sign in."))
    }

    @Test
    fun `rejects zip codes in footers`() {
        assertNull(code("Verify your email preferences any time.\nAcme Inc, 440 N Barranca Ave, Covina, CA 91723"))
    }

    @Test
    fun `rejects tracking numbers`() {
        assertNull(code("Your package with tracking code 1Z999AA10123456784 has shipped"))
    }
}
