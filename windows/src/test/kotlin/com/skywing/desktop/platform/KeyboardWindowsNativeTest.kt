package com.skywing.desktop.platform

import org.junit.Assume.assumeTrue
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The Windows calls the touch keyboard uses answer on this PC (spec section 3). Shows nothing: it never opens, closes or
 * toggles the keyboard. A Windows without the touch keyboard classes (a server image) skips it with the reason.
 */
class KeyboardWindowsNativeTest {
    private fun windowsWithTheKeyboardClasses() {
        assumeTrue("Windows only", System.getProperty("os.name").orEmpty().startsWith("Windows"))
        assumeTrue("the touch keyboard classes are registered", WindowsKeyboard.classesRegistered())
    }

    @Test fun theDocumentedFactoryAnswers() {
        windowsWithTheKeyboardClasses()
        assertTrue(WindowsKeyboard.documentedFactoryAnswers())
    }

    @Test fun thePositionCanBeRead() {
        windowsWithTheKeyboardClasses()
        assertNotNull(WindowsKeyboard.position())
    }

    @Test fun handheldFactsRead() {
        assumeTrue("Windows only", System.getProperty("os.name").orEmpty().startsWith("Windows"))
        // Whatever this PC is, reading it never throws; on the laptop it is not a handheld (no touch screen).
        val facts = WindowsHandheld.read()
        assertTrue(!facts.handheld || facts.builtInTouch)
    }
}
