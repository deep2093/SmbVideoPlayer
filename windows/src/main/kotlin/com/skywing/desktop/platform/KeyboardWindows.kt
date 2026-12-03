package com.skywing.desktop.platform

import com.skywing.desktop.playback.Edid
import com.skywing.desktop.playback.Screens
import com.skywing.desktop.playback.VrrScreen
import com.sun.jna.Function
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.WString
import com.sun.jna.ptr.PointerByReference
import com.sun.jna.win32.StdCallLibrary
import java.awt.Component
import java.awt.KeyboardFocusManager
import java.awt.Window
import java.io.File
import java.util.UUID
import kotlin.math.hypot

/**
 * The Windows calls behind the touch keyboard (M5 Part 1, spec 6.1), through plain JNA and COM vtable slots. The IDs
 * and slots were checked on Windows 11 (spec section 3). Every call answers safely (null, false) when Windows can't, and
 * none waits on the screen thread: `TouchKeyboard` calls them on its own thread.
 */
internal object WindowsKeyboard : KeyboardWindows {
    private const val INPUT_PANE = "Windows.UI.ViewManagement.InputPane"
    private val IID_INPUT_PANE_INTEROP by lazy { guid("75CF2C57-9195-4931-8332-F0B409E916AF") }
    private val IID_INPUT_PANE2 by lazy { guid("8a6b3f26-7090-4793-944c-c3f2cde26276") }
    private val CLSID_FRAMEWORK_INPUT_PANE by lazy { guid("D5120AA3-46BA-44C5-822D-CA8092C1FC72") }
    private val IID_FRAMEWORK_INPUT_PANE by lazy { guid("5752238B-24F0-495A-82F1-2FD593056796") }
    private val CLSID_UI_HOST_NO_LAUNCH by lazy { guid("4ce576fa-83dc-4f88-951c-9d0782b4e376") }
    private val IID_TIP_INVOCATION by lazy { guid("37c994e7-432b-4834-a2f7-dce1f13b834b") }

    private const val CLSCTX_INPROC_SERVER = 1
    private const val CLSCTX_LOCAL_SERVER = 4
    private const val COINIT_APARTMENTTHREADED = 2
    private const val IS_DEFAULT = 0
    private const val IS_PASSWORD = 31
    private const val SW_SHOWNORMAL = 1
    private const val START_WAIT_MS = 300L

    private val comReady = ThreadLocal.withInitial { false }

    /** COM on the calling thread, once: a single-threaded apartment unless the thread already has one. */
    fun initThread() {
        if (comReady.get()) return
        runCatching { Win.ole32?.CoInitializeEx(null, COINIT_APARTMENTTHREADED) }
        comReady.set(true)
    }

    /** Whether this Windows has the keyboard's classes (a server image may not); the native test asks first. */
    fun classesRegistered(): Boolean = frameworkPane()?.also { it.release() } != null && documentedFactoryAnswers()

    /** Whether the InputPane activation factory answers as `IInputPaneInterop`. */
    fun documentedFactoryAnswers(): Boolean = interop()?.also { it.release() } != null

    override fun position(): ScreenRect? = runCatching {
        val pane = frameworkPane() ?: return@runCatching null
        try {
            Memory(16).use { rect ->
                // IFrameworkInputPane::Location (slot 6, after Advise, AdviseWithHWND, Unadvise).
                if (pane.call(6, rect) == 0) ScreenRect(rect.getInt(0), rect.getInt(4), rect.getInt(8), rect.getInt(12)) else null
            }
        } finally {
            pane.release()
        }
    }.getOrNull()

    override fun tryShow(window: Long): Boolean = documented(window, slot = 6)

    override fun tryHide(window: Long): Boolean = documented(window, slot = 7)

    override fun toggle(startIfMissing: Boolean): Boolean = runCatching {
        initThread()
        if (startIfMissing) {
            startKeyboardProgram()
            Thread.sleep(START_WAIT_MS)
        }
        val api = Win.ole32 ?: return@runCatching false
        val out = PointerByReference()
        if (api.CoCreateInstance(CLSID_UI_HOST_NO_LAUNCH, null, CLSCTX_LOCAL_SERVER, IID_TIP_INVOCATION, out) != 0) return@runCatching false
        val tip = out.value ?: return@runCatching false
        try {
            // ITipInvocation::Toggle (slot 3), on the desktop window.
            tip.call(3, Win.user32?.GetDesktopWindow()) == 0
        } finally {
            tip.release()
        }
    }.getOrDefault(false)

    override fun passwordScope(focusWindow: Long, password: Boolean) {
        if (focusWindow == 0L) return
        runCatching { Win.msctf?.SetInputScope(Pointer(focusWindow), if (password) IS_PASSWORD else IS_DEFAULT) }
    }

    /** IInputPane2::TryShow (slot 6) or TryHide (slot 7) on [window]'s InputPane, and Windows' answer. */
    private fun documented(window: Long, slot: Int): Boolean = runCatching {
        val factory = interop() ?: return@runCatching false
        try {
            val pane = PointerByReference()
            // IInputPaneInterop::GetForWindow (slot 6, after IUnknown and IInspectable).
            if (factory.call(6, Pointer(window), IID_INPUT_PANE2, pane) != 0) return@runCatching false
            val inputPane = pane.value ?: return@runCatching false
            try {
                Memory(1).use { answer ->
                    answer.setByte(0, 0)
                    inputPane.call(slot, answer) == 0 && answer.getByte(0).toInt() != 0
                }
            } finally {
                inputPane.release()
            }
        } finally {
            factory.release()
        }
    }.getOrDefault(false)

    private fun interop(): Pointer? = runCatching {
        initThread()
        val api = Win.combase ?: return@runCatching null
        val name = PointerByReference()
        if (api.WindowsCreateString(WString(INPUT_PANE), INPUT_PANE.length, name) != 0) return@runCatching null
        try {
            val factory = PointerByReference()
            if (api.RoGetActivationFactory(name.value, IID_INPUT_PANE_INTEROP, factory) == 0) factory.value else null
        } finally {
            api.WindowsDeleteString(name.value)
        }
    }.getOrNull()

    private fun frameworkPane(): Pointer? = runCatching {
        initThread()
        val api = Win.ole32 ?: return@runCatching null
        val out = PointerByReference()
        if (api.CoCreateInstance(CLSID_FRAMEWORK_INPUT_PANE, null, CLSCTX_INPROC_SERVER, IID_FRAMEWORK_INPUT_PANE, out) == 0) out.value else null
    }.getOrNull()

    /** Starts Windows' touch keyboard program the way the shell does (it can't be started as a plain child process). */
    private fun startKeyboardProgram() {
        val common = System.getenv("CommonProgramFiles") ?: return
        val program = File(common, "microsoft shared\\ink\\TabTip.exe")
        if (program.isFile) Win.shell32?.ShellExecuteW(null, WString("open"), WString(program.path), null, null, SW_SHOWNORMAL)
    }
}

/** What Windows says makes this PC a handheld (spec 6.2); read off the screen thread, and only for a mouse click. */
internal object WindowsHandheld {
    private const val SM_DIGITIZER = 94
    private const val NID_INTEGRATED_TOUCH = 0x01
    private const val SM_CONVERTIBLESLATEMODE = 0x2003

    fun read(): HandheldFacts {
        val user = Win.user32
        val touch = runCatching { ((user?.GetSystemMetrics(SM_DIGITIZER) ?: 0) and NID_INTEGRATED_TOUCH) != 0 }.getOrDefault(false)
        val tablet = runCatching { user != null && user.GetSystemMetrics(SM_CONVERTIBLESLATEMODE) == 0 }.getOrDefault(false)
        val controller = runCatching {
            val api = Win.xinput ?: return@runCatching false
            // XINPUT_STATE: a packet number and the 12-byte XINPUT_GAMEPAD.
            Memory(16).use { state -> (0..3).any { api.XInputGetState(it, state) == 0 } }
        }.getOrDefault(false)
        val inches = runCatching {
            Screens.paths().firstOrNull { it.outputTechnology == VrrScreen.INTERNAL }
                ?.let { Edid.readSizeCm(it.devicePath) }
                ?.let { (width, height) -> hypot(width.toDouble(), height.toDouble()) / 2.54 }
        }.getOrNull()
        return HandheldFacts(touch, tablet, controller, inches)
    }
}

/** The handle of [window] for `TryShow`; 0 when it has none yet. */
internal fun windowHandle(window: Window): Long =
    runCatching { Pointer.nativeValue(Native.getWindowPointer(window)) }.getOrDefault(0L)

/** The native handle of the component with the keyboard focus (its nearest heavyweight one), for `SetInputScope`. */
internal fun focusedHandle(): Long? = runCatching {
    var component: Component? = KeyboardFocusManager.getCurrentKeyboardFocusManager().focusOwner
    while (component != null && component.isLightweight) component = component.parent
    component?.let { Pointer.nativeValue(Native.getComponentPointer(it)) }?.takeIf { it != 0L }
}.getOrNull()

/** A GUID in memory as Windows lays it out: Data1, Data2 and Data3 little-endian, then Data4's eight bytes. */
private fun guid(text: String): Memory {
    val uuid = UUID.fromString(text)
    val high = uuid.mostSignificantBits
    val low = uuid.leastSignificantBits
    return Memory(16).apply {
        setInt(0, (high ushr 32).toInt())
        setShort(4, (high ushr 16).toShort())
        setShort(6, high.toShort())
        for (i in 0 until 8) setByte(8L + i, (low ushr (56 - 8 * i)).toByte())
    }
}

/** Calls vtable [slot] of this COM interface pointer (IUnknown's three methods are slots 0–2). */
private fun Pointer.call(slot: Int, vararg args: Any?): Int {
    val function = Function.getFunction(getPointer(0).getPointer(slot.toLong() * Native.POINTER_SIZE))
    return function.invokeInt(arrayOf<Any?>(this, *args))
}

private fun Pointer.release() {
    call(2)
}

/** The Windows libraries, loaded once; null off Windows or when one can't be loaded. */
private object Win {
    interface Combase : StdCallLibrary {
        fun WindowsCreateString(source: WString, length: Int, string: PointerByReference): Int
        fun WindowsDeleteString(string: Pointer?): Int
        fun RoGetActivationFactory(classId: Pointer?, iid: Pointer, factory: PointerByReference): Int
    }

    interface Ole32 : StdCallLibrary {
        fun CoInitializeEx(reserved: Pointer?, coInit: Int): Int
        fun CoCreateInstance(clsid: Pointer, outer: Pointer?, context: Int, iid: Pointer, out: PointerByReference): Int
    }

    interface User32 : StdCallLibrary {
        fun GetSystemMetrics(index: Int): Int
        fun GetDesktopWindow(): Pointer?
    }

    interface Msctf : StdCallLibrary {
        fun SetInputScope(window: Pointer, scope: Int): Int
    }

    interface XInput : StdCallLibrary {
        fun XInputGetState(index: Int, state: Pointer): Int
    }

    interface Shell32 : StdCallLibrary {
        fun ShellExecuteW(window: Pointer?, verb: WString?, file: WString, parameters: WString?, directory: WString?, show: Int): Pointer?
    }

    private val windows = System.getProperty("os.name").orEmpty().startsWith("Windows")

    private inline fun <reified T : StdCallLibrary> load(name: String): T? =
        if (!windows) null else runCatching { Native.load(name, T::class.java) }.getOrNull()

    val combase: Combase? by lazy { load<Combase>("combase") }
    val ole32: Ole32? by lazy { load<Ole32>("ole32") }
    val user32: User32? by lazy { load<User32>("user32") }
    val msctf: Msctf? by lazy { load<Msctf>("msctf") }
    val xinput: XInput? by lazy { load<XInput>("xinput1_4") }
    val shell32: Shell32? by lazy { load<Shell32>("shell32") }
}
