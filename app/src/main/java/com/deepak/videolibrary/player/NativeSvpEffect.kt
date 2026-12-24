package com.deepak.videolibrary.player

import android.content.Context
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.GLES20 as GL
import androidx.media3.common.GlObjectsProvider
import androidx.media3.common.GlTextureInfo
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.Executor

internal object NativeSvpStream {
    val available: Boolean by lazy { runCatching { System.loadLibrary("skywing_svp_stream") }.isSuccess }
    /** [threads] native workers; [ahead] output frames the engine may prepare before they are requested. */
    external fun create(directory: String, width: Int, height: Int, fpsNum: Long, fpsDen: Long, useGpu: Boolean, threads: Int, ahead: Int): Long
    external fun push(handle: Long, yuv: ByteBuffer)
    external fun render(handle: Long, index: Int, yuv: ByteBuffer): Boolean
    external fun end(handle: Long)
    external fun cancel(handle: Long)
    external fun close(handle: Long)
    /** GPU lab only: set an environment variable for the engine before it loads OpenCL. */
    external fun setEnv(name: String, value: String)

    /** Where the engine finds its sibling libraries (extracted libs, or straight from the APK). */
    fun libraryDirectory(context: Context): String {
        val info = context.applicationInfo
        return if (File(info.nativeLibraryDir, "libsvpflow1_vs.so").isFile) info.nativeLibraryDir
        else info.sourceDir + "!/lib/arm64-v8a"
    }
}

/**
 * Pipeline settings. The OpenCL path (tablet) keeps the validated settings. The CPU path (Adreno phones) works
 * further ahead: its per-frame cost is uneven (p95 about 35 ms, worst about 80 ms at 1080p in the phone probe) and two
 * frames of lookahead (about 33 ms) let one slow frame in twenty miss its slot.
 */
internal object NativeSvpTuning {
    const val GPU_THREADS = 4
    const val GPU_AHEAD = 2
    const val GPU_TEXTURES = 3
    const val GPU_CREDIT = 8
    // Snapdragon (Adreno) GPU path: same threads as the validated GPU path, but more lookahead and buffers, because at
    // 1080p it only has about 5-10% headroom and short slowdowns otherwise made the player drop late frames.
    const val ADRENO_GPU_AHEAD = 4
    const val ADRENO_GPU_TEXTURES = 5
    const val ADRENO_GPU_CREDIT = 10
    const val CPU_THREADS = 6
    const val CPU_AHEAD = 8
    const val CPU_TEXTURES = 5
    const val CPU_CREDIT = 12

    /** What the last native stream actually runs with, for the on-screen overlay. */
    @Volatile var lastStream: String? = null
    /** The same for the line a second: the size the engine works at and what it was asked to run on. */
    @Volatile var lastEngine: EngineFacts? = null
    /** Whether the smoothing has asked Media3 for a film picture and none has come yet (for the line a second). */
    @Volatile var asking = false

    /** Since when the worker waits for a free texture (0: it doesn't): its waiting is counted when it ends, and this tells of one still going on. */
    @Volatile var waitsSinceNs = 0L
    /** Finished pictures that lie with Media3 now and are neither shown nor thrown away yet. */
    val waiting = java.util.concurrent.atomic.AtomicInteger()

    /** Running counters for the playback report: input frames, output frames, outputs that differ from the previous one. */
    val inputs = java.util.concurrent.atomic.AtomicLong()
    val outputs = java.util.concurrent.atomic.AtomicLong()
    val newPictures = java.util.concurrent.atomic.AtomicLong()
    /** Lines about what happens once (the engine opens, gives its first picture, closes), for the report's file. */
    val notes = SmoothNotes()
    /** Writes such a [line] into Android's log and keeps it for the report's file. Waits for nothing. */
    fun say(line: String) { android.util.Log.i(SmoothLog.TAG, line); notes.add(line) }
    /** How often an engine was opened since the app's start: each opening's number, for the log. */
    val runs = java.util.concurrent.atomic.AtomicInteger()
    /** How many messages the engine itself has written since the app's start. */
    val engineSaid = java.util.concurrent.atomic.AtomicInteger()
    /** The engine wrote [words] to the error output. A flood is thinned out for the log, and counted in full. */
    fun engineSays(words: String) {
        if (EngineWords.worthWriting(engineSaid.incrementAndGet())) say(SmoothLog.engineLine(words))
    }
    /** How long each of the smoothing's own steps takes: the longest and the sum of a second, for the line a second. */
    val steps = StepTimes()

    /** Whether the GPU of the last native stream was an Adreno (set on the GL thread). */
    @Volatile var lastAdreno: Boolean = false

    /** User opted in to the OpenCL path on Adreno (with the flush-while-waiting fix below). */
    @Volatile var adrenoGpu: Boolean = false

    /**
     * A trial: Android's performance hint for the smoothing's threads on the chip's way too, with the worker's own
     * time for a picture as the work ([SmoothPace]).
     */
    @Volatile var hintOnTheChip: Boolean = false

    private var adrenoFixReady = false

    /** File the OpenCL wrapper writes a stall report to during playback (watched by the player). */
    fun stallLog(context: Context): File = File(context.filesDir, "gpu-stall.log")

    /**
     * Adreno's OpenCL driver does not start a command whose wait-list event (from another queue) completes after the
     * command was flushed, unless the queue is flushed again. The GPU lab showed the engine hangs at the first frame
     * without help and runs 1080p (clip end and shutdown included) when every queue is flushed again while waiting.
     * Route the engine's OpenCL through the tracing wrapper in that mode. Must run before the engine loads OpenCL.
     */
    @Synchronized
    fun enableAdrenoFix(context: Context) {
        if (adrenoFixReady) return
        NativeSvpStream.setEnv("OSVP_OPENCL_LIB", "libskywing_cl_trace.so")
        NativeSvpStream.setEnv("OSVP_CL_VARIANT", "flushwait")
        NativeSvpStream.setEnv("OSVP_TRACE_FILE", stallLog(context).absolutePath)
        adrenoFixReady = true
    }

    fun isAdreno(): Boolean = GL.glGetString(GL.GL_RENDERER).orEmpty().contains("Adreno", ignoreCase = true)

    /** Without a GL context: whether this is a Qualcomm Snapdragon device (which has an Adreno GPU). */
    fun isQualcommSoc(): Boolean {
        val soc = if (android.os.Build.VERSION.SDK_INT >= 31) android.os.Build.SOC_MANUFACTURER else ""
        return soc.contains("QTI", ignoreCase = true) || soc.contains("Qualcomm", ignoreCase = true) ||
            android.os.Build.HARDWARE.contains("qcom", ignoreCase = true) || lastAdreno
    }

    /** Smoothing quality levels: processing size (the picture is fitted inside, keeping its shape). */
    val LEVEL_NAMES = listOf("720p", "900p", "1080p", "1440p")

    /** A film with smoothing that sticks is built anew ([StuckGuard]). Off only to compare. */
    @Volatile var stuckGuard: Boolean = true

    /** An HDR film may start at the top level whatever the device check allowed, as it did before. On only to compare. */
    @Volatile var hdrFromTheTop: Boolean = false

    /** A size that was too much for this device is kept, and films start under it. Off only to compare. */
    @Volatile var rememberFailed: Boolean = true
    /**
     * When set (width, height), smoothed frames smaller than this are enlarged to fit inside it with a sharp bicubic
     * filter, in the same GPU pass that turns the engine's picture into colour. The motion work still runs at the
     * quality level's size; only the finished frame gets bigger and crisper.
     */
    @Volatile var upscaleTarget: IntArray? = null

    /** Android is asked for its sustained performance mode while smoothing runs, where the device has one. Off only to compare. */
    @Volatile var askSustained: Boolean = true
    /**
     * HDR smoothing experiment (5 Nov 2026). Media3 hands HDR frames to effects as linear BT.2020 light in half-float
     * textures. The engine still works on 8-bit pictures, so each frame is PQ-encoded (the HDR curve, which spends its
     * steps where the eye sees them) into 8-bit YUV for the engine, and the engine's frames are decoded back to linear
     * light for the screen. HDR stays HDR; the cost is 8 instead of 10 bits per colour (possible slight banding).
     */
    @Volatile var hdrAllowed: Boolean = false

    /**
     * The smoothing's worker stays out of Media3 while Media3 resets its place in a film ([JumpGate]). Off only to
     * compare the two ways in one app file.
     */
    @Volatile var jumpGate: Boolean = true

    /** For the playback report: what the last played video was (HDR detection, codec, colour info) and the screen's HDR state. */
    @Volatile var lastVideoInfo: String = "(none yet)"
    /** One line a second while a video plays WITHOUT smoothing (frames shown, dropped, file fps, screen refresh rate); last 180 kept. */
    private val normalLog = java.util.ArrayDeque<String>()
    @Synchronized fun logNormal(line: String) { normalLog.addLast(line); while (normalLog.size > 180) normalLog.removeFirst() }
    @Synchronized fun normalLogText(): String = if (normalLog.isEmpty()) "(none)\n" else normalLog.joinToString("\n") + "\n"
    fun levelSize(level: Int): IntArray = when (level.coerceIn(0, 3)) {
        0 -> intArrayOf(1280, 720)
        1 -> intArrayOf(1600, 900)
        2 -> intArrayOf(1920, 1080)
        else -> intArrayOf(2560, 1440)
    }

    /** Raise the calling thread so the engine's worker threads (created from it, inheriting its priority) keep up. */
    fun boostCurrentThread() {
        runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_DISPLAY) }
    }

    /** Thread ids whose name starts with [prefix]: our worker and the engine threads it created (they inherit its name). */
    fun threadIds(prefix: String): IntArray {
        val tasks = File("/proc/self/task").listFiles() ?: return IntArray(0)
        return tasks.mapNotNull { dir ->
            val name = runCatching { File(dir, "comm").readText().trim() }.getOrNull() ?: return@mapNotNull null
            if (name.startsWith(prefix)) dir.name.toIntOrNull() else null
        }.toIntArray()
    }
}

/** SDR preview engine. Media3 owns output scheduling and the audio clock. */
@androidx.annotation.OptIn(UnstableApi::class)
internal class NativeSvpEffect(private val controller: NativeSvpController, private val gpuOverride: Boolean? = null) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        check(!useHdr || NativeSvpTuning.hdrAllowed) { "Native interpolation currently supports SDR only" }
        check(NativeSvpStream.available) { "Native interpolation libraries are unavailable" }
        return NativeSvpShader(NativeSvpStream.libraryDirectory(context), controller, gpuOverride, context.applicationContext, useHdr)
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
private class NativeSvpShader(
    private val directory: String,
    private val controller: NativeSvpController,
    private val gpuOverride: Boolean?,
    private val appContext: Context,
    /** Frames arrive (and must leave) as linear BT.2020 light in half-float textures. */
    private val hdr: Boolean = false,
) : GlShaderProgram {
    private var input: GlShaderProgram.InputListener = object : GlShaderProgram.InputListener {}
    private var output: GlShaderProgram.OutputListener = object : GlShaderProgram.OutputListener {}
    private var errors = GlShaderProgram.ErrorListener {}
    private var errorExecutor = Executor { it.run() }
    private val lock = Object()
    private var credit = false
    private var count = 0
    private var consumed = 0
    private var creditLimit = NativeSvpTuning.GPU_CREDIT
    private var useGpu = true
    @Volatile private var ended = false
    @Volatile private var active = true
    @Volatile private var finished = false
    private var handle = 0L
    private var worker: Thread? = null
    private var width = 0
    private var height = 0
    private var outWidth = 0
    private var outHeight = 0
    /** The film's rate and grid: on which beat each picture falls, and when each output is shown. */
    private val beat = SmoothingBeat()
    @Volatile private var lastUs = 0L
    @Volatile private var requestedEndUs = Long.MAX_VALUE
    private var first: ByteBuffer? = null
    private var readback: ByteBuffer? = null
    private var previous: ByteBuffer? = null // the picture that went into the engine last, for filling missed beats
    private var readFbo = 0
    private var packedTexture = 0
    private var packedWidth = 0
    private var packedHeight = 0
    private var inputConverter: GlProgram? = null
    private val textures = mutableListOf<GlTextureInfo>()
    private val free = java.util.ArrayDeque<GlTextureInfo>()
    private var handedOver = 0 // under lock: finished pictures that lie with Media3
    @Volatile private var openStartNs = 0L // when the engine in use began to open
    @Volatile private var run = 0 // its number among all openings
    private var filmIndex = -1 // which film of the list this stream is
    @Volatile private var standsAside = false // the engine can't take this film's rate and the screen was asked to play it without smoothing
    private var asideTold = false
    private var provider: GlObjectsProvider? = null
    // How often a worker was stopped. A worker goes on only while this is what it was at its start: one that was given
    // up as stuck (stop() waits for it only so long) finds it moved when it wakes, and ends without touching a later run.
    private val stops = java.util.concurrent.atomic.AtomicInteger()
    private val decoderEnd: (Long) -> Unit = { timeUs ->
        synchronized(lock) {
            requestedEndUs = timeUs
            if (active && count > 0 && lastUs >= timeUs && !standsAside) {
                if (handle == 0L) fail(IllegalStateException("Native smoothing requires two decoded frames"))
                else {
                    ended = true; NativeSvpStream.end(handle)
                    NativeSvpTuning.say(SmoothLog.line("end", "run" to run, "why" to "decoder", "pictures" to count))
                }
            }
        }
    }
    init { controller.bind(decoderEnd) }

    override fun setInputListener(listener: GlShaderProgram.InputListener) {
        input = listener
        synchronized(lock) { credit = false; NativeSvpTuning.asking = false }
        offerInput()
    }
    override fun setOutputListener(listener: GlShaderProgram.OutputListener) { output = listener }
    override fun setErrorListener(executor: Executor, listener: GlShaderProgram.ErrorListener) {
        errorExecutor = executor; errors = listener
    }
    private fun fail(e: Throwable) {
        active = false
        if (handle != 0L) NativeSvpStream.cancel(handle)
        synchronized(lock) { lock.notifyAll() }
        controller.gate.wake()
        errorExecutor.execute { errors.onError(VideoFrameProcessingException(e)) }
    }
    private fun offerInput() {
        val ready = synchronized(lock) {
            if (active && (!ended || finished) && !credit && (finished || count - consumed < creditLimit)) { credit = true; NativeSvpTuning.asking = true; true } else false
        }
        if (ready) controller.stale.asking()
        if (ready) input.onReadyToAcceptInputFrame()
    }
    override fun queueInputFrame(glObjectsProvider: GlObjectsProvider, texture: GlTextureInfo, timeUs: Long) {
        try {
            if (finished) {
                stop("restart")
                standsAside = false
                count = 0; consumed = 0; ended = false; active = true; finished = false; requestedEndUs = Long.MAX_VALUE
            }
            synchronized(lock) { check(credit); credit = false; NativeSvpTuning.asking = false }
            if (count > 0 && isAgain(timeUs, lastUs)) {
                // Left out, and the time stays that of the later one. If the film ends with it, decoderEnd has ended the stream.
                input.onInputFrameProcessed(texture)
                offerInput()
                return
            }
            if (count == 0) {
                width = texture.width and -2; height = texture.height and -2
                check(width > 0 && height > 0)
                beat.first(timeUs)
                filmIndex = controller.filmNow
                asideTold = false
                provider = glObjectsProvider
                val ids = IntArray(1); GL.glGenFramebuffers(1, ids, 0); readFbo = ids[0]
                packedWidth = (width + 3) / 4
                packedHeight = (width * height * 3 / 2 + packedWidth * 4 - 1) / (packedWidth * 4)
                packedTexture = GlUtil.createTexture(packedWidth, packedHeight, false)
                readback = ByteBuffer.allocateDirect(packedWidth * packedHeight * 4)
                previous = ByteBuffer.allocateDirect(packedWidth * packedHeight * 4)
                inputConverter = GlProgram(
                    "attribute vec2 aPosition; void main(){gl_Position=vec4(aPosition,0.,1.);}",
                    "precision highp float; uniform sampler2D uRgb; uniform vec2 uSize; uniform float uPackedWidth;" +
                        // SDR: the picture's own colours, limited-range BT.709 YUV. HDR: linear light PQ-encoded first,
                        // then full-range BT.2020 YUV, so all 256 steps go to the picture.
                        (if (hdr) HDR_PQ_OETF + "vec3 px(vec2 uv){return pqOetf(texture2D(uRgb,uv).rgb);}" +
                            "const vec3 KY=vec3(.2627,.6780,.0593); const float KB=1.8814; const float KR=1.4746;" +
                            "const float Y0=0.; const float YS=255.; const float CS=255.;"
                        else "vec3 px(vec2 uv){return texture2D(uRgb,uv).rgb;}" +
                            "const vec3 KY=vec3(.2126,.7152,.0722); const float KB=1.8556; const float KR=1.5748;" +
                            "const float Y0=16.; const float YS=219.; const float CS=224.;") +
                        "float valueAt(float i){float area=uSize.x*uSize.y; if(i>=area*1.5)return 0.;" +
                        "if(i<area){vec2 xy=vec2(mod(i,uSize.x),floor(i/uSize.x));" +
                        "vec3 c=px((xy+.5)/uSize);return (Y0+YS*dot(c,KY))/255.;}" +
                        "float j=mod(i-area,area*.25);vec2 xy=vec2(mod(j,uSize.x*.5),floor(j/(uSize.x*.5)))*2.;" +
                        "vec3 c=(px((xy+vec2(.5,.5))/uSize)+px((xy+vec2(1.5,.5))/uSize)+" +
                        "px((xy+vec2(.5,1.5))/uSize)+px((xy+vec2(1.5,1.5))/uSize))*.25;" +
                        "float y=dot(c,KY);float uv=i<area*1.25?(c.b-y)/KB:(c.r-y)/KR;" +
                        "return clamp((128.+CS*uv)/255.,0.,1.);}" +
                        "void main(){float i=(floor(gl_FragCoord.y)*uPackedWidth+floor(gl_FragCoord.x))*4.;" +
                        "gl_FragColor=vec4(valueAt(i),valueAt(i+1.),valueAt(i+2.),valueAt(i+3.));}").apply {
                    setBufferAttribute("aPosition", floatArrayOf(-1f,-1f,1f,-1f,-1f,1f,1f,1f), 2)
                    setFloatsUniform("uSize", floatArrayOf(width.toFloat(), height.toFloat()))
                    setFloatUniform("uPackedWidth", packedWidth.toFloat())
                }
            }
            check(width == texture.width and -2 && height == texture.height and -2) { "Native input size changed without a flush" }
            check(count == 0 || timeUs > lastUs) { "Native input timestamps must increase" }
            val pixels = checkNotNull(readback)
            val readStart = System.nanoTime()
            GL.glBindFramebuffer(GL.GL_FRAMEBUFFER, readFbo)
            GL.glFramebufferTexture2D(GL.GL_FRAMEBUFFER, GL.GL_COLOR_ATTACHMENT0, GL.GL_TEXTURE_2D, packedTexture, 0)
            check(GL.glCheckFramebufferStatus(GL.GL_FRAMEBUFFER) == GL.GL_FRAMEBUFFER_COMPLETE)
            GL.glViewport(0, 0, packedWidth, packedHeight)
            checkNotNull(inputConverter).apply {
                use(); setSamplerTexIdUniform("uRgb", texture.texId, 0); bindAttributesAndUniforms()
            }
            val dither = GL.glIsEnabled(GL.GL_DITHER)
            val blend = GL.glIsEnabled(GL.GL_BLEND)
            GL.glDisable(GL.GL_DITHER); GL.glDisable(GL.GL_BLEND)
            GL.glDrawArrays(GL.GL_TRIANGLE_STRIP, 0, 4)
            pixels.clear()
            GL.glReadPixels(0, 0, packedWidth, packedHeight, GL.GL_RGBA, GL.GL_UNSIGNED_BYTE, pixels)
            if (dither) GL.glEnable(GL.GL_DITHER)
            if (blend) GL.glEnable(GL.GL_BLEND)
            GlUtil.checkGlError()
            NativeSvpTuning.steps.note(SmoothStep.READ, System.nanoTime() - readStart)
            var pushed = 1
            if (count == 0) {
                val pushStart = System.nanoTime()
                first = ByteBuffer.allocateDirect(pixels.capacity()).apply { put(pixels); rewind() }
                NativeSvpTuning.steps.note(SmoothStep.PUSH, System.nanoTime() - pushStart)
            } else {
                if (handle == 0L) {
                    val settled = beat.settle(controller.fileRate.toDouble(), timeUs, remembered = controller.measured)
                    // A film of about 60 pictures a second plays without smoothing where the player's screen can arrange
                    // that: the screen is told once, and the engine goes on until the screen has built the player anew.
                    if (settled == Settled.SMOOTH_ALREADY && !asideTold) { asideTold = true; controller.aside(filmIndex, "fast") }
                    // A rate the engine can't take: no engine can be opened. Where the screen can play the film without
                    // smoothing, no more pictures are asked for until it has built the player anew; else it is an error.
                    if (settled == Settled.UNSUPPORTED) {
                        check(controller.aside(filmIndex, "rate")) { "Unsupported source frame rate" }
                        standsAside = true
                        input.onInputFrameProcessed(texture)
                        return
                    }
                    open()
                    NativeSvpStream.push(handle, checkNotNull(first)); first = null
                }
                // The picture is snapped to its beat of the film's steady grid: left out, or pushed once, after the picture
                // before it has filled the beats that were missed.
                val push = beat.pushes(timeUs, count)
                pushed = push.before + push.now
                beat.takeMeasured()?.let { controller.measuredFor(filmIndex, it) } // for this film's next opening
                // Two seconds of pictures showed about 60 a second: the screen is told once, and smoothing goes on until it acts.
                if (!asideTold && beat.alreadySmooth) { asideTold = true; controller.aside(filmIndex, "fast") }
                val pushStart = System.nanoTime()
                if (push.before > 0) {
                    val before = checkNotNull(previous)
                    repeat(push.before) {
                        before.rewind()
                        NativeSvpStream.push(handle, before)
                    }
                }
                if (push.now > 0) {
                    pixels.rewind()
                    NativeSvpStream.push(handle, pixels)
                }
                NativeSvpTuning.steps.note(SmoothStep.PUSH, System.nanoTime() - pushStart)
            }
            // This picture went in: it is the one before the next, and the next is read into the other buffer.
            if (pushed > 0) { readback = previous; previous = pixels }
            synchronized(lock) {
                lastUs = timeUs
                controller.newestFilmUs = timeUs
                count += pushed
                NativeSvpTuning.inputs.incrementAndGet()
                if (lastUs >= requestedEndUs) {
                    check(handle != 0L) { "Native smoothing requires two decoded frames" }
                    ended = true; NativeSvpStream.end(handle)
                    NativeSvpTuning.say(SmoothLog.line("end", "run" to run, "why" to "reached", "pictures" to count))
                }
            }
            input.onInputFrameProcessed(texture)
            if (handle != 0L && worker == null) startWorker()
            offerInput()
        } catch (e: Throwable) { fail(e) }
    }
    private fun open() {
        // Adreno OpenCL stalled during live playback on the S26 Ultra. Keep rendering
        // on GLES, but run interpolation on the CPU for this GPU family.
        val adreno = NativeSvpTuning.isAdreno()
        NativeSvpTuning.lastAdreno = adreno
        useGpu = gpuOverride ?: (!adreno || NativeSvpTuning.adrenoGpu)
        if (useGpu && adreno) NativeSvpTuning.enableAdrenoFix(appContext)
        val adrenoGpuPath = useGpu && adreno
        val threads = if (useGpu) NativeSvpTuning.GPU_THREADS else NativeSvpTuning.CPU_THREADS
        val ahead = when {
            adrenoGpuPath -> NativeSvpTuning.ADRENO_GPU_AHEAD
            useGpu -> NativeSvpTuning.GPU_AHEAD
            else -> NativeSvpTuning.CPU_AHEAD
        }
        val outputs = when {
            adrenoGpuPath -> NativeSvpTuning.ADRENO_GPU_TEXTURES
            useGpu -> NativeSvpTuning.GPU_TEXTURES
            else -> NativeSvpTuning.CPU_TEXTURES
        }
        creditLimit = when {
            adrenoGpuPath -> NativeSvpTuning.ADRENO_GPU_CREDIT
            useGpu -> NativeSvpTuning.GPU_CREDIT
            else -> NativeSvpTuning.CPU_CREDIT
        }
        openStartNs = System.nanoTime()
        run = NativeSvpTuning.runs.incrementAndGet()
        handle = NativeSvpStream.create(directory, width, height, beat.fpsNum, beat.fpsDen, useGpu, threads, ahead)
        check(handle != 0L)
        val createdNs = System.nanoTime()
        // Finished frames are enlarged to the requested size (never shrunk), keeping the picture's shape.
        outWidth = width
        outHeight = height
        NativeSvpTuning.upscaleTarget?.let { target ->
            val scale = minOf(target[0].toDouble() / width, target[1].toDouble() / height)
            if (scale > 1.05) {
                outWidth = (width * scale).toInt() and -2
                outHeight = (height * scale).toInt() and -2
            }
        }
        val backend = if (useGpu) "OpenCL" else "CPU"
        NativeSvpTuning.lastEngine = EngineFacts(width, height, backend)
        NativeSvpTuning.lastStream = "${width}x$height $backend · $threads threads · $ahead ahead" +
            (if (outWidth != width) " → ${outWidth}x$outHeight sharp" else "") +
            (if (hdr) " · HDR (PQ 8-bit)" else "")
        android.util.Log.i("NativeSvp", "Stream ${width}x$height source=${beat.fpsNum}/${beat.fpsDen} output=60 analysis=half backend=$backend threads=$threads ahead=$ahead outputs=$outputs")
        repeat(outputs) {
            // HDR frames leave as half-float linear light, as Media3 expects between HDR effects.
            val texture = checkNotNull(provider).createBuffersForTexture(GlUtil.createTexture(outWidth, outHeight, hdr), outWidth, outHeight)
            textures.add(texture); free.add(texture)
        }
        NativeSvpTuning.say(SmoothLog.line("open", "run" to run, "ms" to SmoothLog.msOf(System.nanoTime() - openStartNs),
            "engineMs" to SmoothLog.msOf(createdNs - openStartNs), "size" to "${width}x$height", "backend" to backend,
            "threads" to threads, "ahead" to ahead, "outputs" to outputs, "hdr" to (if (hdr) 1 else 0), "rate" to "${beat.fpsNum}/${beat.fpsDen}"))
    }
    private fun startWorker() {
        val display = EGL14.eglGetCurrentDisplay()
        val parent = EGL14.eglGetCurrentContext()
        val configList = arrayOfNulls<EGLConfig>(1); val configCount = IntArray(1)
        check(EGL14.eglChooseConfig(display, intArrayOf(EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT, EGL14.EGL_RED_SIZE, 8,
            EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8, EGL14.EGL_NONE),
            0, configList, 0, 1, configCount, 0) && configCount[0] > 0)
        val shared = EGL14.eglCreateContext(display, configList[0], parent,
            intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
        check(shared != EGL14.EGL_NO_CONTEXT)
        val surface = EGL14.eglCreatePbufferSurface(display, configList[0],
            intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
        check(surface != EGL14.EGL_NO_SURFACE)
        GL.glFinish()
        val mine = stops.get()
        val goesOn = { active && stops.get() == mine }
        worker = Thread({
            val yuvTextures = IntArray(3)
            val workerFbo = IntArray(1)
            var converter: GlProgram? = null
            var hint: AutoCloseable? = null // a PerformanceHintManager.Session on Android 13+
            try {
                // The engine's pool threads are created from this thread on first use and inherit its priority and name.
                if (!useGpu) NativeSvpTuning.boostCurrentThread()
                check(EGL14.eglMakeCurrent(display, surface, surface, shared))
                val pixels = ByteBuffer.allocateDirect(width * height * 3 / 2)
                GL.glGenTextures(3, yuvTextures, 0)
                GL.glPixelStorei(GL.GL_UNPACK_ALIGNMENT, 1)
                for (p in 0..2) {
                    GL.glBindTexture(GL.GL_TEXTURE_2D, yuvTextures[p])
                    GL.glTexParameteri(GL.GL_TEXTURE_2D, GL.GL_TEXTURE_MIN_FILTER, GL.GL_LINEAR)
                    GL.glTexParameteri(GL.GL_TEXTURE_2D, GL.GL_TEXTURE_MAG_FILTER, GL.GL_LINEAR)
                    GL.glTexParameteri(GL.GL_TEXTURE_2D, GL.GL_TEXTURE_WRAP_S, GL.GL_CLAMP_TO_EDGE)
                    GL.glTexParameteri(GL.GL_TEXTURE_2D, GL.GL_TEXTURE_WRAP_T, GL.GL_CLAMP_TO_EDGE)
                    GL.glTexImage2D(GL.GL_TEXTURE_2D, 0, GL.GL_LUMINANCE, width shr (if (p == 0) 0 else 1),
                        height shr (if (p == 0) 0 else 1), 0, GL.GL_LUMINANCE, GL.GL_UNSIGNED_BYTE, null)
                }
                GL.glGenFramebuffers(1, workerFbo, 0)
                val upscaling = outWidth != width || outHeight != height
                // Catmull-Rom bicubic (nine texture reads) for the picture detail; colour is soft enough for plain filtering.
                val sharpLuma = "uniform vec2 uYSize; float lumaAt(vec2 uv){" +
                    "vec2 sp=uv*uYSize; vec2 t1=floor(sp-.5)+.5; vec2 f=sp-t1;" +
                    "vec2 w0=f*(-.5+f*(1.-.5*f)); vec2 w1=1.+f*f*(-2.5+1.5*f); vec2 w2=f*(.5+f*(2.-1.5*f)); vec2 w3=f*f*(-.5+.5*f);" +
                    "vec2 w12=w1+w2; vec2 o12=w2/w12;" +
                    "vec2 a=(t1-1.)/uYSize; vec2 b=(t1+o12)/uYSize; vec2 c=(t1+2.)/uYSize;" +
                    "float r=texture2D(uY,vec2(a.x,a.y)).r*w0.x*w0.y+texture2D(uY,vec2(b.x,a.y)).r*w12.x*w0.y+texture2D(uY,vec2(c.x,a.y)).r*w3.x*w0.y" +
                    "+texture2D(uY,vec2(a.x,b.y)).r*w0.x*w12.y+texture2D(uY,vec2(b.x,b.y)).r*w12.x*w12.y+texture2D(uY,vec2(c.x,b.y)).r*w3.x*w12.y" +
                    "+texture2D(uY,vec2(a.x,c.y)).r*w0.x*w3.y+texture2D(uY,vec2(b.x,c.y)).r*w12.x*w3.y+texture2D(uY,vec2(c.x,c.y)).r*w3.x*w3.y;" +
                    "return r;} "
                val lumaRead = if (upscaling) "lumaAt(vTex)" else "texture2D(uY,vTex).r"
                converter = GlProgram(
                    "attribute vec2 aPosition; varying vec2 vTex; void main(){gl_Position=vec4(aPosition,0.,1.);vTex=aPosition*.5+.5;}",
                    "precision highp float; varying vec2 vTex; uniform sampler2D uY; uniform sampler2D uU; uniform sampler2D uV; " +
                        (if (upscaling) sharpLuma else "") +
                        (if (hdr) {
                            // Back from the engine's PQ-encoded full-range BT.2020 YUV to linear light for Media3.
                            HDR_PQ_EOTF +
                                "void main(){float y=" + lumaRead + ";" +
                                "float u=texture2D(uU,vTex).r-128./255.;" +
                                "float v=texture2D(uV,vTex).r-128./255.;" +
                                "vec3 pq=clamp(vec3(y+1.4746*v,y-.164553*u-.571353*v,y+1.8814*u),0.,1.);" +
                                "gl_FragColor=vec4(pqEotf(pq),1.);}"
                        } else {
                            "void main(){float y=((" + lumaRead + ")-16./255.)*(255./219.);" +
                                "float u=(texture2D(uU,vTex).r-128./255.)*(255./224.);" +
                                "float v=(texture2D(uV,vTex).r-128./255.)*(255./224.);" +
                                "gl_FragColor=vec4(y+1.5748*v,y-.187324*u-.468124*v,y+1.8556*u,1.);}"
                        }))
                converter.setBufferAttribute("aPosition", floatArrayOf(-1f,-1f,1f,-1f,-1f,1f,1f,1f), 2)
                if (upscaling) converter.setFloatsUniform("uYSize", floatArrayOf(width.toFloat(), height.toFloat()))
                var index = 0
                var lastPrint = 0L
                while (goesOn()) {
                    val waitStart = System.nanoTime()
                    NativeSvpTuning.waitsSinceNs = waitStart
                    val texture = synchronized(lock) {
                        while (goesOn() && free.isEmpty()) lock.wait()
                        if (goesOn()) free.removeFirst() else null
                    }
                    NativeSvpTuning.waitsSinceNs = 0L
                    if (texture == null) break
                    NativeSvpTuning.steps.note(SmoothStep.WAIT, System.nanoTime() - waitStart)
                    if (pastEnd(index)) { synchronized(lock) { free.add(texture) }; break }
                    val renderStart = System.nanoTime()
                    if (!NativeSvpStream.render(handle, index, pixels) || !goesOn() || pastEnd(index)) {
                        synchronized(lock) { free.add(texture) }; break
                    }
                    NativeSvpTuning.steps.note(SmoothStep.RENDER, System.nanoTime() - renderStart)
                    NativeSvpTuning.outputs.incrementAndGet()
                    // Cheap picture fingerprint (64 luma samples) to tell new pictures from repeats in the report.
                    var print = 17L
                    val step = maxOf(1, width * height / 64)
                    for (k in 0 until 64) print = print * 31 + pixels.get(minOf(k * step, width * height - 1))
                    if (print != lastPrint) { NativeSvpTuning.newPictures.incrementAndGet(); lastPrint = print }
                    val pace = SmoothPace.hintFor(useGpu, NativeSvpTuning.hintOnTheChip)
                    if (pace == SmoothPace.Hint.AS_BEFORE && android.os.Build.VERSION.SDK_INT >= 33) {
                        // Tell the system these threads need a frame every 16.7 ms, so it keeps them on fast cores.
                        if (hint == null && index == 30) hint = runCatching {
                            val ids = NativeSvpTuning.threadIds("SkyWing-native")
                            appContext.getSystemService(android.os.PerformanceHintManager::class.java)
                                ?.takeIf { ids.isNotEmpty() }?.createHintSession(ids, 16_666_667L)
                        }.getOrNull()
                        (hint as? android.os.PerformanceHintManager.Session)?.let { session ->
                            runCatching { session.reportActualWorkDuration(System.nanoTime() - renderStart) }
                        }
                    }
                    val drawStart = System.nanoTime()
                    var offset = 0
                    for (p in 0..2) {
                        val pw = width shr (if (p == 0) 0 else 1)
                        val ph = height shr (if (p == 0) 0 else 1)
                        pixels.position(offset)
                        GL.glActiveTexture(GL.GL_TEXTURE0 + p)
                        GL.glBindTexture(GL.GL_TEXTURE_2D, yuvTextures[p])
                        GL.glTexSubImage2D(GL.GL_TEXTURE_2D, 0, 0, 0, pw, ph, GL.GL_LUMINANCE, GL.GL_UNSIGNED_BYTE, pixels)
                        offset += pw * ph
                    }
                    GL.glBindFramebuffer(GL.GL_FRAMEBUFFER, workerFbo[0])
                    GL.glFramebufferTexture2D(GL.GL_FRAMEBUFFER, GL.GL_COLOR_ATTACHMENT0, GL.GL_TEXTURE_2D, texture.texId, 0)
                    GL.glViewport(0, 0, outWidth, outHeight)
                    converter.use()
                    converter.setSamplerTexIdUniform("uY", yuvTextures[0], 0)
                    converter.setSamplerTexIdUniform("uU", yuvTextures[1], 1)
                    converter.setSamplerTexIdUniform("uV", yuvTextures[2], 2)
                    converter.bindAttributesAndUniforms()
                    GL.glDrawArrays(GL.GL_TRIANGLE_STRIP, 0, 4)
                    GL.glFinish(); GlUtil.checkGlError()
                    NativeSvpTuning.steps.note(SmoothStep.DRAW, System.nanoTime() - drawStart)
                    if (pace == SmoothPace.Hint.WORK && android.os.Build.VERSION.SDK_INT >= 31) {
                        // Android's hint for the worker and the engine's threads it started (they carry its name). The work
                        // for a picture is the engine's call and the colour pass, without the waiting for a free texture;
                        // Android is asked to keep it within the worker's part of a beat. Asked for once those threads are there.
                        if (hint == null && index == 30) {
                            val ids = NativeSvpTuning.threadIds("SkyWing-native")
                            hint = runCatching {
                                appContext.getSystemService(android.os.PerformanceHintManager::class.java)
                                    ?.takeIf { ids.isNotEmpty() }?.createHintSession(ids, SmoothPace.TARGET_NS)
                            }.getOrNull()
                            NativeSvpTuning.say(SmoothPace.sessionLine(run, ids.size, hint != null))
                        }
                        (hint as? android.os.PerformanceHintManager.Session)?.let { session ->
                            runCatching { session.reportActualWorkDuration(System.nanoTime() - renderStart) }
                        }
                    }
                    if (!goesOn()) break
                    // The worker's calls into Media3 go through the gate: while Media3 resets its place they wait there,
                    // and a worker that is stopped meanwhile leaves without its call.
                    val number = index
                    if (!controller.gate.pass(goesOn) {
                            synchronized(lock) { NativeSvpTuning.waiting.set(++handedOver) }
                            controller.stale.handing()
                            output.onOutputFrameAvailable(texture, if (ended) minOf(lastUs, beat.outputUs(number)) else beat.outputUs(number))
                        }) break
                    if (index == 0) NativeSvpTuning.say(SmoothLog.line("first", "run" to run, "ms" to SmoothLog.msOf(System.nanoTime() - openStartNs),
                        "renderMs" to SmoothLog.msOf(drawStart - renderStart)))
                    index++
                    synchronized(lock) { consumed = beat.consumed(index, count) }
                    if (!controller.gate.pass(goesOn) { offerInput() }) break
                }
                if (goesOn() && ended) {
                    // The stream can only be finished when every picture is back from Media3. How long that takes is
                    // written down after 1, 2, 4, 8 ... seconds of waiting.
                    val waitStart = System.nanoTime()
                    var said = 0
                    synchronized(lock) {
                        while (goesOn() && free.size < textures.size) {
                            lock.wait(1000)
                            val seconds = ((System.nanoTime() - waitStart) / 1_000_000_000L).toInt()
                            if (goesOn() && free.size < textures.size && seconds >= (1 shl said)) {
                                said++
                                NativeSvpTuning.say(SmoothLog.line("endwait", "run" to run, "s" to seconds, "out" to textures.size - free.size))
                            }
                        }
                    }
                    controller.gate.pass(goesOn) { finishStream() }
                }
            } catch (e: Throwable) { if (goesOn()) fail(e) }
            finally {
                runCatching { hint?.close() }
                converter?.delete()
                GL.glDeleteTextures(3, yuvTextures, 0)
                GL.glDeleteFramebuffers(1, workerFbo, 0)
                EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                EGL14.eglDestroySurface(display, surface); EGL14.eglDestroyContext(display, shared)
                EGL14.eglReleaseThread()
            }
        }, "SkyWing-native-interpolation").also { it.start() }
    }
    private fun pastEnd(index: Int): Boolean = synchronized(lock) {
        ended && beat.pastEnd(index, lastUs)
    }
    override fun releaseOutputFrame(texture: GlTextureInfo) {
        synchronized(lock) {
            if (active && textures.contains(texture) && !free.contains(texture)) {
                free.add(texture); lock.notifyAll()
                NativeSvpTuning.waiting.set(--handedOver)
            }
        }
    }
    private fun finishStream() {
        NativeSvpTuning.say(SmoothLog.line("finish", "run" to run, "pictures" to count))
        finished = true
        output.onCurrentOutputStreamEnded()
        // End-of-stream can consume the last input credit while draining a full queue.
        // Advertise one credit for the next stream; queueInputFrame resets its graph on the GL thread.
        val ready = synchronized(lock) { if (!credit) { credit = true; NativeSvpTuning.asking = true; true } else false }
        if (ready) input.onReadyToAcceptInputFrame()
    }
    override fun signalEndOfCurrentInputStream() {
        NativeSvpTuning.say(SmoothLog.line("end", "run" to run, "why" to "media3", "pictures" to count, "engine" to (if (handle != 0L) 1 else 0)))
        ended = true
        // Without a picture the stream is finished at once. So is a stream that ends when the one before it was finished
        // and no film picture has come since: every end Media3 tells of is passed on.
        if (count == 0 || standsAside || finished) { finishStream(); return }
        try {
            if (handle == 0L) { open(); NativeSvpStream.push(handle, checkNotNull(first)); first = null }
            NativeSvpStream.end(handle)
            if (worker == null) startWorker()
        } catch (e: Throwable) { fail(e) }
    }
    private fun stop(why: String, reportStuck: Boolean = false) {
        val stopStartNs = System.nanoTime()
        val hadEngine = handle != 0L
        active = false
        stops.incrementAndGet()
        if (handle != 0L) NativeSvpStream.cancel(handle)
        synchronized(lock) { lock.notifyAll() }
        controller.gate.wake() // a worker that waits at the gate sees that it is stopped
        // Never wait forever: a worker stuck inside the GPU driver would otherwise freeze Media3's video thread and
        // with it any fallback. A stuck worker and its native stream are abandoned (a small leak) instead.
        val running = worker
        running?.join(1500)
        val stuck = running?.isAlive == true
        worker = null
        val joinedNs = System.nanoTime()
        if (handle != 0L) { if (!stuck) NativeSvpStream.close(handle); handle = 0 }
        if (hadEngine) NativeSvpTuning.say(SmoothLog.line("close", "run" to run, "ms" to SmoothLog.msOf(System.nanoTime() - stopStartNs),
            "joinMs" to SmoothLog.msOf(joinedNs - stopStartNs), "engineMs" to SmoothLog.msOf(System.nanoTime() - joinedNs),
            "stuck" to (if (stuck) 1 else 0), "why" to why))
        // A worker that did not stop within 1.5 s is stuck in the graphics driver, and every later seek would wait the
        // same 1.5 s on Media3's video thread. Report it once as a lasting failure so the player turns smoothing off
        // for this video instead of retrying.
        if (stuck && reportStuck) errorExecutor.execute { errors.onError(VideoFrameProcessingException(IllegalStateException(STUCK_MESSAGE))) }
        textures.forEach { it.release() }; textures.clear(); free.clear()
        synchronized(lock) { handedOver = 0; NativeSvpTuning.waiting.set(0) }
        if (readFbo != 0) GL.glDeleteFramebuffers(1, intArrayOf(readFbo), 0)
        if (packedTexture != 0) GL.glDeleteTextures(1, intArrayOf(packedTexture), 0)
        inputConverter?.delete(); inputConverter = null; packedTexture = 0
        readFbo = 0; first = null; readback = null; previous = null
    }
    override fun flush() {
        // Written down for Android's log: that this flush came to its end, and how long it took; or that it failed.
        val flushStartNs = System.nanoTime()
        try {
            stop("flush", reportStuck = true)
            // The worker is stopped: what it handed to Media3 or asked of it since Media3 began this jump is written down.
            controller.stale.close(run, flushStartNs)?.let { NativeSvpTuning.say(it) }
            controller.newestFilmUs = Long.MIN_VALUE
            standsAside = false
            count = 0; consumed = 0; credit = false; ended = false; active = true; finished = false; requestedEndUs = Long.MAX_VALUE
            NativeSvpTuning.asking = false
            input.onFlush(); offerInput()
            NativeSvpTuning.say(SmoothLog.line("flushed", "run" to run, "ms" to SmoothLog.msOf(System.nanoTime() - flushStartNs)))
        } catch (e: Throwable) {
            NativeSvpTuning.say(SmoothLog.line("flushfail", "run" to run, "what" to e.javaClass.simpleName))
            throw e
        }
    }
    override fun release() { controller.unbind(decoderEnd); stop("release") }
}

/**
 * Fits the picture into the processing size of the chosen smoothing quality, keeping its shape, never enlarging, and
 * aligning to four pixels for the half-size analysis. [gpuMax] applies to the GPU engine; [cpuMax] to CPU smoothing on
 * Snapdragon phones whose GPU path is off.
 */
@androidx.annotation.OptIn(UnstableApi::class)
internal class NativeSvpScale(
    private val gpuMax: IntArray = intArrayOf(1920, 1080),
    private val cpuMax: IntArray = intArrayOf(1280, 720),
) : androidx.media3.effect.GlMatrixTransformation {
    private val identity = GlUtil.create4x4IdentityMatrix()
    override fun configure(inputWidth: Int, inputHeight: Int): androidx.media3.common.util.Size {
        val cpu = NativeSvpTuning.isAdreno() && !NativeSvpTuning.adrenoGpu
        val box = if (cpu) cpuMax else gpuMax
        // Upright (portrait) videos get the box turned the same way: 1080x1920 instead of squeezing into 1920x1080.
        val size = SmoothingWatch.fit(box, inputWidth, inputHeight)
        return androidx.media3.common.util.Size(size[0], size[1])
    }
    override fun getGlMatrixArray(presentationTimeUs: Long): FloatArray = identity
}

/** BT.2100 PQ: linear light (1.0 = 10,000 nits) to the PQ curve, and back. GLSL ES 2 snippets. */
private const val HDR_PQ_OETF =
    "vec3 pqOetf(vec3 l){const float m1=2610./16384.;const float m2=2523./4096.*128.;const float c1=3424./4096.;" +
        "const float c2=2413./4096.*32.;const float c3=2392./4096.*32.;" +
        "vec3 p=pow(clamp(l,0.,1.),vec3(m1));return pow((c1+c2*p)/(1.+c3*p),vec3(m2));}"
private const val HDR_PQ_EOTF =
    "vec3 pqEotf(vec3 e){const float m1=2610./16384.;const float m2=2523./4096.*128.;const float c1=3424./4096.;" +
        "const float c2=2413./4096.*32.;const float c3=2392./4096.*32.;" +
        "vec3 t=pow(clamp(e,0.,1.),vec3(1./m2));t=max(t-c1,0.)/(c2-c3*t);return pow(t,vec3(1./m1));}"

/** How far back a picture may be to count as the same once more: one picture, at the lowest rate the engine takes (10 a second). */
private const val AGAIN_US = 100_000L

/**
 * Whether the picture at [timeUs] only comes again after the one at [lastUs]. Where two of the server's conversions meet
 * after a jump, one picture may come twice (D-136). Further back it is a jump that Media3 didn't flush.
 */
internal fun isAgain(timeUs: Long, lastUs: Long) = timeUs <= lastUs && lastUs - timeUs <= AGAIN_US

/** Message of the lasting failure raised when the smoothing worker is stuck in the graphics driver. */
internal const val STUCK_MESSAGE = "smoothing worker stuck in the graphics driver"
