package app.shilex.android.coding

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CodeRulesTest {
    private val pkg = "app.jarvis.notes"
    private val good = "package app.jarvis.notes\n\nclass MainActivity : android.app.Activity()"

    @Test fun slugKeepsLettersAndDigits() {
        assertEquals("mynotesapp", CodeRules.slug("My Notes App!"))
        assertEquals("notes2", CodeRules.slug("Notes 2"))
        assertNull(CodeRules.slug("123"))
        assertNull(CodeRules.slug("!!!"))
        assertEquals(20, CodeRules.slug("a".repeat(50))!!.length)
    }

    @Test fun extractsFencedOrPlainCode() {
        assertEquals(good, CodeRules.extractKotlin("Here:\n```kotlin\n$good\n```\nenjoy"))
        assertEquals(good, CodeRules.extractKotlin(good))
        assertNull(CodeRules.extractKotlin("I can't do that."))
    }

    @Test fun problemsAreCaught() {
        assertNull(CodeRules.problem(good, pkg))
        assertNotNull(CodeRules.problem(good.replace("notes", "other"), pkg))
        assertNotNull(CodeRules.problem("$good\nRuntime.getRuntime().exec(\"x\")", pkg))
        assertNotNull(CodeRules.problem(good + "x".repeat(CodeRules.MAX_CODE), pkg))
        assertNotNull(CodeRules.problem("package $pkg\nclass Other", pkg))
    }

    @Test fun templateNamesTheApp() {
        val files = CodeRules.templateFiles("notes", "Notes")
        assertTrue(files.getValue("apps/notes/build.gradle.kts").contains("applicationId = \"app.jarvis.notes\""))
        assertTrue(files.getValue("apps/notes/src/main/AndroidManifest.xml").contains("android:label=\"Notes\""))
        assertTrue(files.getValue("apps/notes/settings.gradle.kts").contains("rootProject.name = \"notes\""))
        assertEquals("apps/notes/src/main/java/app/jarvis/notes/MainActivity.kt", CodeRules.sourcePath("notes"))
    }

    @Test fun workflowHasInputAndGuard() {
        assertTrue(CodeRules.WORKFLOW.contains("workflow_dispatch"))
        assertTrue(CodeRules.WORKFLOW.contains("run-name: Build " + "$" + "{{ inputs.project }}"))
        assertTrue(CodeRules.WORKFLOW.contains("grep -Eq"))
        assertTrue(CodeRules.WORKFLOW.contains("gh release create"))
    }

    @Test fun labelIsCleaned() {
        assertEquals("Notes", CodeRules.label(" <Notes> "))
        assertEquals("My App", CodeRules.label("<>"))
    }

    @Test fun buildErrorsAreShort() {
        val log = "2026-12-04T10:31:37.5Z e: file:///home/runner/work/r/r/apps/x/src/main/java/A.kt:5:3 Unresolved reference 'foo'\n" +
            "2026-12-04T10:31:37.6Z noise\n" +
            "2026-12-04T10:31:37.7Z e: file:///home/runner/work/r/r/apps/x/src/main/java/A.kt:5:3 Unresolved reference 'foo'"
        val errors = CodeRules.buildErrors(log)
        assertEquals(1, errors.size)
        assertEquals("e: A.kt:5:3 Unresolved reference 'foo'", errors[0])
    }
}
