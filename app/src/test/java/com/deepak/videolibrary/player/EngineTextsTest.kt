package com.deepak.videolibrary.player

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * The texts the smoothing's engine is opened with: how it searches for what moves, and how it draws the pictures
 * between two of the film's. They stand in the engine's wrapper (`native_svp_stream.cpp`), which is built into a file
 * of its own, so both are looked at: the source, and the file that goes into the app.
 */
class EngineTextsTest {
    private val source = File("src/main/cpp/native_svp_stream.cpp").readText()

    /** What the wrapper hands the engine: the text of the search, the text of the drawing, and 1 for a search at half the picture's size. */
    private val handed = Regex("\"(\\{block[^\"]*)\",[^\"]*\"(\\{rate[^\"]*)\",\\s*(\\d)\\s*\\)").find(source)!!.groupValues.drop(1)

    /** The search is done in a picture of half the size. */
    @Test fun theSearchIsDoneAtHalfTheSize() = assertEquals("1", handed[2])

    /** The search follows blocks of 16 points, each lying a quarter over the next. */
    @Test fun theSearchsText() = assertEquals("{block:{w:16,overlap:2}}", handed[0])

    /** Where what moves is drawn between two film pictures. */
    @Test fun theDrawingsText() {
        // Way 11 puts what moves at its place in time from both film pictures alike.
        assertEquals("{rate:{abs:true,num:60,den:1},algo:11,mask:{cover:80,area:30}}", handed[1])
    }

    /**
     * What a device was measured with and what was too much for it is kept under names with this number. Whoever changes
     * a text above that has gone out to people raises it, so that nothing measured with the old text goes on counting.
     */
    @Test fun theNumberUnderWhichADevicesLimitsAreKeptBelongsToTheseTexts() = assertEquals(3, SmoothingState.ENGINE)

    /** The built file is not in git: where it lies in the folder, it must be the one of this source. */
    @Test fun theBuiltWrapperHoldsTheTextsOfItsSource() {
        val built = File("src/main/jniLibs/arm64-v8a/libskywing_svp_stream.so")
        assumeTrue("no engine files in the folder", built.isFile)
        val bytes = String(built.readBytes(), Charsets.ISO_8859_1)
        for (text in handed.take(2)) assertTrue("the built wrapper is not the one of its source: it lacks $text", "$text\u0000" in bytes)
    }
}
