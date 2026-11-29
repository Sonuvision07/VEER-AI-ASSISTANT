package com.veer.assistant

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VeerRecognitionLanguageErrorTest {
    @Test fun bothLanguageErrorsTriggerFallback() {
        assertTrue(VeerRecognitionLanguage.isLanguageError(12))
        assertTrue(VeerRecognitionLanguage.isLanguageError(13))
        assertFalse(VeerRecognitionLanguage.isLanguageError(7))
    }
}
