package com.deepak.videolibrary.ui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * One choice, one chip, one switch and one tick box for the whole app (owner, 2026-12-15: "do to all the toggles and
 * options for all themes"). A screen that draws Material's own control gets Material's colours, not the checked ones,
 * so only Controls.kt may call them.
 */
class OneSharedControlTest {
    private val raw = Regex("""(?<![A-Za-z0-9_])(Switch|SegmentedButton|FilterChip|Checkbox|RadioButton|TriStateCheckbox)\(""")

    @Test fun onlyTheSharedControlsFileDrawsMaterialChoicesSwitchesAndTickBoxes() {
        val sources = File("src/main/java")
        assertTrue("run from the app module: ${sources.absolutePath}", sources.isDirectory)
        val found = sources.walkTopDown()
            .filter { it.isFile && it.extension == "kt" && it.name != "Controls.kt" }
            .flatMap { file ->
                file.readLines().mapIndexedNotNull { index, line ->
                    val code = line.substringBefore("//")
                    if (raw.containsMatchIn(code)) "${file.name}:${index + 1}" else null
                }
            }
            .toList()
        assertTrue("Use SkyChoice, SkyChip, SkySwitch or SkyCheckbox here: $found", found.isEmpty())
    }
}
