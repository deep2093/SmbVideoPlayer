package com.deepak.videolibrary.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import kotlin.math.roundToInt

/** The faces in a picture of [width] x [height]: the same on every screen, whichever way it is held. */
internal data class BannerFocus(val width: Int, val height: Int, val faces: List<BannerFace>)

/**
 * The faces found in the banner's pictures, so each picture is looked at once: the last 32 in memory, the last
 * [capacity] as small files of places (never pictures) in the app's cache. Named by [bannerPictureId], which holds no
 * name or folder and changes with the picture. One picture is looked at at a time.
 */
internal class BannerFocusCache(private val directory: File, private val capacity: Int = 192) {
    private val gate = Mutex()
    private val memory = LinkedHashMap<String, BannerFocus>(32, 0.75f, true)

    /** What is known at once. */
    @Synchronized fun peek(id: String): BannerFocus? = memory[id]

    @Synchronized private fun keep(id: String, focus: BannerFocus) {
        memory[id] = focus
        if (memory.size > minOf(capacity, 32)) memory.remove(memory.keys.first())
    }

    /** What was found before, on an earlier day too. */
    suspend fun saved(id: String): BannerFocus? =
        peek(id) ?: withContext(Dispatchers.IO) { read(File(directory, id)) }?.also { keep(id, it) }

    /** The same, or else what [look] finds now. A picture that could not be read (null) is tried again next time. */
    suspend fun get(id: String, look: () -> BannerFocus?): BannerFocus? = withContext(Dispatchers.IO) {
        gate.withLock { saved(id) ?: look()?.also { keep(id, it); write(File(directory, id), it) } }
    }

    private fun read(file: File): BannerFocus? = try {
        if (!file.isFile) null else DataInputStream(file.inputStream().buffered()).use { input ->
            val width = input.readInt()
            val height = input.readInt()
            val count = input.readInt()
            if (width < 1 || height < 1 || count !in 0..MOST) return null
            val faces = List(count) {
                val face = BannerFace(input.readFloat(), input.readFloat(), input.readFloat(), input.readFloat())
                if (!(face.left >= 0f && face.top >= 0f && face.left < face.right && face.top < face.bottom &&
                        face.right <= 1f && face.bottom <= 1f)) return null
                face
            }
            if (input.read() != -1) return null
            file.setLastModified(System.currentTimeMillis())
            BannerFocus(width, height, faces)
        }
    } catch (_: IOException) { null }

    private fun write(file: File, focus: BannerFocus) {
        try {
            directory.mkdirs()
            // Whole or not at all: an app stopped here leaves one unfinished file, which is written over next time.
            val part = File(directory, "pending")
            DataOutputStream(part.outputStream().buffered()).use { output ->
                output.writeInt(focus.width)
                output.writeInt(focus.height)
                output.writeInt(focus.faces.size)
                for (face in focus.faces) for (edge in floatArrayOf(face.left, face.top, face.right, face.bottom)) output.writeFloat(edge)
            }
            if (!part.renameTo(file)) part.delete()
            val files = directory.listFiles() ?: return
            files.filter { it != file }.sortedBy { it.lastModified() }.take((files.size - capacity).coerceAtLeast(0)).forEach { it.delete() }
        } catch (_: IOException) {
            // No room to keep it: the banner shows all the same, and the picture is looked at again another time.
        }
    }

    companion object { const val MOST = 16 }
}

/** Looks for faces in a picture that is already on this device. Nothing is read from the drive and nothing is sent. */
internal object BannerFaces {
    @Volatile private var kept: BannerFocusCache? = null
    private var finder: FaceFinder? = null

    fun cache(context: Context): BannerFocusCache = kept ?: synchronized(this) {
        kept ?: BannerFocusCache(File(context.cacheDir, "banner-faces-v1")).also { kept = it }
    }

    /** Null when [file] is no picture that can be read. Takes a moment: not on the main thread. */
    @Synchronized fun look(context: Context, file: File): BannerFocus? = try {
        val info = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, info)
        val height = bannerFrameHeight(file.name, info.outHeight)
        if (info.outWidth <= 0 || height <= 0) null else small(file, info.outWidth, height, strip = height != info.outHeight)?.let { picture ->
            val pixels = IntArray(picture.width * picture.height)
            picture.getPixels(pixels, 0, picture.width, 0, 0, picture.width, picture.height)
            val found = finder ?: FaceFinder(context.assets.open("yunet_2023mar.f32").use { it.readBytes() }).also { finder = it }
            BannerFocus(info.outWidth, height, found.find(pixels, picture.width, picture.height).take(BannerFocusCache.MOST))
        }
    } catch (_: Exception) {
        // Whatever a damaged picture brings up: it stays in the middle, and the banner goes on.
        null
    } catch (_: OutOfMemoryError) {
        // A phone with little memory to give: the picture stays in the middle.
        null
    }

    /** The picture no larger than the finder needs; of a strip or a moving picture, its first frame. */
    @Suppress("DEPRECATION")
    private fun small(file: File, width: Int, height: Int, strip: Boolean): Bitmap? {
        val longest = maxOf(width, height)
        val options = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inSampleSize = 1
            while (longest / (inSampleSize * 2) >= FaceFinder.LONGEST) inSampleSize *= 2
        }
        val read = if (strip) {
            val decoder = BitmapRegionDecoder.newInstance(file.path, false) ?: return null
            try { decoder.decodeRegion(Rect(0, 0, width, height), options) } finally { decoder.recycle() }
        } else BitmapFactory.decodeFile(file.path, options)
        if (read == null) return null
        val scale = FaceFinder.LONGEST / maxOf(read.width, read.height).toFloat()
        if (scale >= 1f) return read
        return Bitmap.createScaledBitmap(read, (read.width * scale).roundToInt().coerceAtLeast(1), (read.height * scale).roundToInt().coerceAtLeast(1), true)
    }
}

/** What is known of one picture. */
internal class BannerFound(known: BannerFocus?) {
    var focus by mutableStateOf(known)

    /** Whether it has been asked what is known. Until then, a frame or two, the picture is not drawn. */
    var asked by mutableStateOf(known != null)
}

/** The faces in [file]: at once when they are known, else as soon as they are found. */
@Composable
internal fun rememberBannerFound(id: String, file: File): BannerFound {
    val context = LocalContext.current.applicationContext
    val found = remember(id) { BannerFound(BannerFaces.cache(context).peek(id)) }
    LaunchedEffect(found, file) {
        if (found.focus != null) return@LaunchedEffect
        val cache = BannerFaces.cache(context)
        found.focus = cache.saved(id)
        found.asked = true
        if (found.focus != null) return@LaunchedEffect
        found.focus = cache.get(id) { BannerFaces.look(context, file) }
    }
    return found
}
