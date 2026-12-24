package com.deepak.videolibrary

import android.app.Application
import androidx.test.platform.app.InstrumentationRegistry
import com.deepak.videolibrary.artwork.ArtworkMode
import com.deepak.videolibrary.settings.SettingsStore
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.UUID

/** Phase 6C: a Virtual folder that another device deletes and brings back has the cover that was picked for it here. */
class FolderCoversTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
    private val services = ServiceLocator(app, "covers-${UUID.randomUUID()}", SettingsStore(app))
    private val covers get() = services.folderCovers

    @After fun close() = services.db.close()

    private suspend fun pick(key: String) = services.artwork.setMode(key, ArtworkMode.FIRST_FRAME)
    private fun kept(vararg keys: String) = keys.map(services.artwork::hasStoredData)

    @Test fun aFolderThatComesBackHasItsCover() = runBlocking {
        services.artwork.ensureLoaded()
        pick("vset:v1")
        pick("vset:v1:alpha")
        pick("vset:v10")
        covers.virtualFolders(gone = listOf("v1" to "Sample"), made = emptyList())
        assertEquals("only its own", listOf(false, false, true), kept("vset:v1", "vset:v1:alpha", "vset:v10"))
        covers.virtualFolders(gone = emptyList(), made = listOf("other" to "Other", "s1" to "SAMPLE"))
        assertEquals("its subfolders' too, by its name", listOf(true, true, false), kept("vset:s1", "vset:s1:alpha", "vset:other"))
    }

    @Test fun aCoverThatIsThereStays() = runBlocking {
        services.artwork.ensureLoaded()
        pick("vset:v1")
        pick("vset:s1")
        covers.virtualFolders(gone = listOf("v1" to "Sample"), made = listOf("s1" to "Sample"))
        assertEquals("the kept one waits on", listOf(true, true), kept("vset:s1", covers.savedKey("vset", "Sample")))
    }
}
