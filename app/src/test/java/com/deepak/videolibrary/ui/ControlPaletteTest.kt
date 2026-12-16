package com.deepak.videolibrary.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Choices and switches in every look (owner, 2026-12-15: "these option get confusing as both looks same when one of
 * them selected ... do to all the toggles and options for all themes"). The chosen part of a choice is a solid pill in
 * the opposite shade of the page, so it never depends on a theme's accent; a switch is green when on and grey when off.
 */
class ControlPaletteTest {
    /** All 14 looks, each with glass Clear, glass Tinted and the glass effect off. */
    private val variants: List<Pair<String, LibraryTheme>> = libraryThemes.flatMap { look ->
        listOf(
            "${look.id} clear" to glassLook(look, glassOn = true, tinted = false),
            "${look.id} tinted" to glassLook(look, glassOn = true, tinted = true),
            "${look.id} glass off" to glassLook(look, glassOn = false, tinted = false),
        )
    }

    @Test fun everyLookIsChecked() {
        assertEquals(78, variants.size)
    }

    @Test fun theChosenPartStandsOutFromTheOthersInEveryLook() {
        variants.forEach { (name, theme) ->
            val palette = choicePalette(theme)
            unders(theme).forEach { under ->
                val notChosen = palette.track.compositeOver(under)
                assertTrue("$name chosen against not chosen", contrast(palette.pill, notChosen) >= 3f)
            }
        }
    }

    @Test fun wordsOnAChoiceAreReadableChosenOrNot() {
        variants.forEach { (name, theme) ->
            val palette = choicePalette(theme)
            assertTrue("$name words on the chosen part", contrast(palette.onPill, palette.pill) >= 4.5f)
            unders(theme).forEach { under ->
                val notChosen = palette.track.compositeOver(under)
                assertTrue("$name words on the other parts", contrast(palette.label, notChosen) >= 4.5f)
            }
        }
    }

    @Test fun aSwitchIsColouredWhenOnAndGreyWhenOff() {
        variants.forEach { (name, theme) ->
            val palette = switchPalette(theme)
            unders(theme).forEach { under ->
                val off = palette.offTrack.compositeOver(under)
                assertTrue("$name on is coloured", colourfulness(palette.onTrack) >= 0.35f)
                assertTrue("$name off is grey", colourfulness(off) <= 0.12f)
            }
        }
    }

    @Test fun theSwitchKnobShowsOnItsTrackOnAndOff() {
        variants.forEach { (name, theme) ->
            val palette = switchPalette(theme)
            assertTrue("$name knob when on", contrast(palette.thumb, palette.onTrack) >= 3f)
            unders(theme).forEach { under ->
                assertTrue("$name knob when off", contrast(palette.thumb, palette.offTrack.compositeOver(under)) >= 3f)
            }
        }
    }

    /** Settings > Videos banner: in the small pictures of the sizes, how far down the banner goes is all there is to see. */
    @Test fun theBannerShowsInTheSmallPicturesOfItsSizesInEveryLook() {
        val pale = variants.map { (name, theme) -> name to contrast(bannerTint(theme).compositeOver(theme.background), theme.background) }
            .filter { (_, against) -> against < 3f }
        assertTrue("too pale to see: $pale", pale.isEmpty())
    }

    /** The player's panels are dark in every look, so a day theme's controls must not turn dark there too. */
    @Test fun onThePlayersDarkPanelEveryLookUsesItsNightColours() {
        val panel = Color(0xEE202020).compositeOver(Color.Black)
        libraryThemes.forEach { theme ->
            val choice = choicePalette(theme, onDark = true)
            val notChosen = choice.track.compositeOver(panel)
            assertTrue("${theme.id} chosen against not chosen", contrast(choice.pill, notChosen) >= 3f)
            assertTrue("${theme.id} words on the chosen part", contrast(choice.onPill, choice.pill) >= 4.5f)
            assertTrue("${theme.id} words on the other parts", contrast(choice.label, notChosen) >= 4.5f)
            val switch = switchPalette(theme, onDark = true)
            assertTrue("${theme.id} knob when off", contrast(switch.thumb, switch.offTrack.compositeOver(panel)) >= 3f)
        }
    }

    /** What a control can sit on: the page itself, or a card or panel drawn over it. */
    private fun unders(theme: LibraryTheme): List<Color> {
        val page = theme.wallpaper.firstOrNull() ?: theme.background
        return listOf(page, (theme.panelFill ?: theme.card).compositeOver(page))
    }

    private fun contrast(a: Color, b: Color): Float {
        val (hi, lo) = listOf(a.luminance(), b.luminance()).sortedDescending()
        return (hi + 0.05f) / (lo + 0.05f)
    }

    /** 0 for a grey, towards 1 for a pure colour. */
    private fun colourfulness(color: Color): Float = maxOf(color.red, color.green, color.blue) - minOf(color.red, color.green, color.blue)
}
