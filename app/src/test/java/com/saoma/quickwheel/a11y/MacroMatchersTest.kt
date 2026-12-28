package com.saoma.quickwheel.a11y

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MacroMatchersTest {

    @Test
    fun windowMatchesByPackage() {
        assertTrue(MacroMatchers.matchesWindow("com.app", null, "com.app", null))
        assertFalse(MacroMatchers.matchesWindow("com.app", null, "com.other", null))
    }

    @Test
    fun windowTitleIsCheckedWhenAvailable() {
        assertTrue(MacroMatchers.matchesWindow("com.app", "收付款", "com.app", "收付款 - 微信"))
        assertFalse(MacroMatchers.matchesWindow("com.app", "收付款", "com.app", "聊天"))
    }

    @Test
    fun emptyPackageMatchesAnything() {
        assertTrue(MacroMatchers.matchesWindow(null, null, "com.any", null))
        assertTrue(MacroMatchers.matchesWindow("", null, null, null))
    }
}
