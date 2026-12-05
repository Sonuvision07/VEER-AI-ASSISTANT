package app.shilex.android.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class SecurityTest {
    @Test fun obviousScamIsHigh() {
        val r = ScamCheck.assess("URGENT: Your SBI account will be blocked today. Update KYC now http://sbi-kyc-update.xyz/login and share OTP")
        assertEquals(ScamCheck.Level.High, r.level)
        assertTrue(r.reasons.any { it.contains("not the official") })
        assertTrue(r.links.isNotEmpty())
    }

    @Test fun lotteryWithShortLinkIsNotLow() {
        val r = ScamCheck.assess("Congratulations you won a prize! Claim at bit.ly/abc123")
        assertTrue(r.level != ScamCheck.Level.Low)
    }

    @Test fun friendlyMessageIsLow() {
        val r = ScamCheck.assess("Kal 5 baje milte hain, cafe me. Aa jana!")
        assertEquals(ScamCheck.Level.Low, r.level)
        assertTrue(r.links.isEmpty())
    }

    @Test fun apkAndIpLinksAreCaught() {
        val r = ScamCheck.assess("Install https://192.168.4.5/app.apk to get your refund")
        assertTrue(r.reasons.any { it.contains("number address") })
        assertTrue(r.reasons.any { it.contains(".apk") })
    }

    @Test fun realBankSiteIsNotFlaggedAsFake() {
        val r = ScamCheck.assess("Statement ready at https://www.hdfc.com/statements")
        assertTrue(r.reasons.none { it.contains("not the official") })
    }

    @Test fun describeAdvisesOnlyWhenNeeded() {
        assertTrue(ScamCheck.describe(ScamCheck.assess("OTP is 1234, urgent, send now")).contains("Don't tap the link"))
        assertTrue(ScamCheck.describe(ScamCheck.assess("see you soon")).contains("Looks okay"))
    }

    private val today = LocalDate.of(2026, 12, 5)
    private fun settings(lock: Boolean = true, adb: Boolean = false, patch: LocalDate? = today.minusDays(30), acc: List<String> = emptyList(), apps: List<AppAccess> = emptyList()) =
        SecurityReport.Settings(lock, adb, patch, acc, apps, today)

    @Test fun cleanPhoneSaysSo() = assertTrue(SecurityReport.build(settings()).startsWith("Nothing worrying"))

    @Test fun reportsEachProblem() {
        val text = SecurityReport.build(
            settings(
                lock = false, adb = true, patch = today.minusDays(400), acc = listOf("Shady Helper"),
                apps = listOf(AppAccess("Free Flashlight", true, setOf(SecurityReport.SMS, SecurityReport.CAMERA))),
            ),
        )
        assertTrue(text.startsWith("5 things"))
        assertTrue(text.contains("No screen lock"))
        assertTrue(text.contains("USB debugging"))
        assertTrue(text.contains("security update"))
        assertTrue(text.contains("Shady Helper"))
        assertTrue(text.contains("Free Flashlight (not from Play Store)"))
    }

    @Test fun watchListRules() {
        val calm = AppAccess("Maps", false, setOf(SecurityReport.LOCATION))
        val heavy = AppAccess("SMS Spy", false, setOf(SecurityReport.SMS, SecurityReport.CALLS))
        val side = AppAccess("Game", true, setOf(SecurityReport.CAMERA, SecurityReport.MIC, SecurityReport.CONTACTS))
        val names = SecurityReport.watch(listOf(calm, heavy, side)).map { it.name }
        assertEquals(listOf("Game", "SMS Spy"), names)
    }
}
