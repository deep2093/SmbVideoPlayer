package com.skywing.desktop.network

import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.Structure
import com.sun.jna.WString
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.PointerByReference
import com.sun.jna.win32.StdCallLibrary

/** One share of a server, as NetShareEnum gives it: its name and its STYPE_* type. */
internal data class NetShare(val name: String, val type: Int)

/** NetShareEnum's answer: [code] 0 and the shares, or a Windows error code. */
internal data class ShareListing(val code: Int, val shares: List<NetShare>)

/** CredReadW's answer: [code] 0 with the entry's user name and comment, 1168 for none, or another Windows error code. */
internal data class CredentialRead(val code: Int, val user: String?, val comment: String?)

/**
 * The Windows calls SkyWing signs in with, one method per call, in Kotlin types; each returns a Windows error code
 * (0 = done). [WindowsSmbApi] makes the calls; tests use a fake. Every call blocks.
 *
 * A password is a CharArray here and goes to Windows without ever becoming a String; the methods read it and leave
 * clearing it to the caller.
 */
internal interface SmbApi {
    /**
     * NetUseGetInfo level 0 on this PC; NetApiBufferFree frees Windows' buffer. 0 when Windows already has a
     * connection to [remote], whoever made it; 2250 when it has none; another Windows error code when it can't tell.
     */
    fun findConnection(remote: String): Int

    /** WNetAddConnection2W, CONNECT_TEMPORARY, no drive letter. A null [user] or [password] lets Windows choose. */
    fun addConnection(remote: String, user: String?, password: CharArray?): Int

    /** WNetCancelConnection2W without force: Windows keeps a connection that still has open files. */
    fun cancelConnection(remote: String): Int

    /** WNetGetLastErrorW: the network provider's own code after an addConnection answered 1208, on the same thread. */
    fun lastProviderError(): Int

    /** NetShareEnum level 1 for [host]; NetApiBufferFree frees Windows' buffer. */
    fun shares(host: String): ShareListing

    /** CredReadW of the CRED_TYPE_DOMAIN_PASSWORD entry for [target]; CredFree frees it. Never reads the password. */
    fun readCredential(target: String): CredentialRead

    /** CredWriteW of a CRED_TYPE_DOMAIN_PASSWORD entry, CRED_PERSIST_LOCAL_MACHINE, with [comment]. */
    fun writeCredential(target: String, user: String, password: CharArray, comment: String): Int

    /** CredDeleteW of the CRED_TYPE_DOMAIN_PASSWORD entry for [target]. */
    fun deleteCredential(target: String): Int
}

/** Windows' NETRESOURCEW (x64: dwScope 0, dwType 4, dwDisplayType 8, dwUsage 12, lpLocalName 16 ... lpProvider 40; 48 bytes). */
@Structure.FieldOrder("dwScope", "dwType", "dwDisplayType", "dwUsage", "lpLocalName", "lpRemoteName", "lpComment", "lpProvider")
internal class NetResourceW : Structure() {
    @JvmField var dwScope: Int = 0
    @JvmField var dwType: Int = 0
    @JvmField var dwDisplayType: Int = 0
    @JvmField var dwUsage: Int = 0
    @JvmField var lpLocalName: WString? = null
    @JvmField var lpRemoteName: WString? = null
    @JvmField var lpComment: WString? = null
    @JvmField var lpProvider: WString? = null
}

/** Windows' SHARE_INFO_1 (x64: shi1_netname 0, shi1_type 8, shi1_remark 16; 24 bytes). */
@Structure.FieldOrder("netname", "type", "remark")
internal class ShareInfo1(memory: Pointer? = null) : Structure(memory) {
    @JvmField var netname: Pointer? = null
    @JvmField var type: Int = 0
    @JvmField var remark: Pointer? = null
}

/**
 * Windows' CREDENTIALW (x64 offsets as `CredentialProbe`: Flags 0, Type 4, TargetName 8, Comment 16, LastWritten 24,
 * CredentialBlobSize 32, CredentialBlob 40, Persist 48, AttributeCount 52, Attributes 56, TargetAlias 64, UserName 72;
 * 80 bytes).
 */
@Structure.FieldOrder(
    "flags", "type", "targetName", "comment", "lastWrittenLow", "lastWrittenHigh", "credentialBlobSize", "credentialBlob",
    "persist", "attributeCount", "attributes", "targetAlias", "userName",
)
internal class CredentialW(memory: Pointer? = null) : Structure(memory) {
    @JvmField var flags: Int = 0
    @JvmField var type: Int = 0
    @JvmField var targetName: WString? = null
    @JvmField var comment: WString? = null
    @JvmField var lastWrittenLow: Int = 0
    @JvmField var lastWrittenHigh: Int = 0
    @JvmField var credentialBlobSize: Int = 0
    @JvmField var credentialBlob: Pointer? = null
    @JvmField var persist: Int = 0
    @JvmField var attributeCount: Int = 0
    @JvmField var attributes: Pointer? = null
    @JvmField var targetAlias: WString? = null
    @JvmField var userName: WString? = null
}

/**
 * [chars] as UTF-16 in native memory, with a terminating NUL when [withNul]; null when that is no bytes at all. The
 * characters are copied as they are, never through a String. Zero it with `clear()` right after the call that reads it.
 */
internal fun utf16(chars: CharArray, withNul: Boolean): Memory? {
    val length = chars.size + if (withNul) 1 else 0
    if (length == 0) return null
    return Memory(length * 2L).apply {
        write(0, chars, 0, chars.size)
        if (withNul) setShort(chars.size * 2L, 0)
    }
}

/** The [count] SHARE_INFO_1 entries NetShareEnum put one after another at [start]. */
internal fun sharesAt(start: Pointer, count: Int): List<NetShare> {
    val stride = ShareInfo1().size().toLong()
    return (0 until count).map { i ->
        val entry = ShareInfo1(start.share(i * stride)).apply { read() }
        NetShare(entry.netname?.getWideString(0).orEmpty(), entry.type)
    }
}

/** The user name and comment of the CREDENTIALW CredReadW put at [credential]; its password blob isn't read. */
internal fun signInAt(credential: Pointer): CredentialRead {
    val entry = CredentialW(credential).apply { read() }
    return CredentialRead(0, entry.userName?.toString(), entry.comment?.toString())
}

/** The real calls, through mpr.dll, netapi32.dll and advapi32.dll; ERROR_NOT_SUPPORTED (50) where one can't load. */
internal object WindowsSmbApi : SmbApi {
    @Suppress("FunctionName")
    private interface Mpr : StdCallLibrary {
        fun WNetAddConnection2W(resource: NetResourceW, password: Pointer?, user: WString?, flags: Int): Int
        fun WNetCancelConnection2W(name: WString, flags: Int, force: Boolean): Int
        fun WNetGetLastErrorW(error: IntByReference, errorText: CharArray, errorTextSize: Int, provider: CharArray, providerSize: Int): Int
    }

    @Suppress("FunctionName")
    private interface Netapi32 : StdCallLibrary {
        fun NetShareEnum(server: WString, level: Int, buffer: PointerByReference, preferredMax: Int, read: IntByReference, total: IntByReference, resume: IntByReference): Int
        fun NetUseGetInfo(server: WString?, useName: WString, level: Int, buffer: PointerByReference): Int
        fun NetApiBufferFree(buffer: Pointer): Int
    }

    @Suppress("FunctionName")
    private interface Advapi32 : StdCallLibrary {
        fun CredReadW(target: WString, type: Int, flags: Int, credential: PointerByReference): Boolean
        fun CredWriteW(credential: CredentialW, flags: Int): Boolean
        fun CredDeleteW(target: WString, type: Int, flags: Int): Boolean
        fun CredFree(buffer: Pointer)
    }

    private val mpr: Mpr? by lazy { runCatching { Native.load("mpr", Mpr::class.java) }.getOrNull() }
    private val netapi: Netapi32? by lazy { runCatching { Native.load("netapi32", Netapi32::class.java) }.getOrNull() }
    private val advapi: Advapi32? by lazy { runCatching { Native.load("advapi32", Advapi32::class.java) }.getOrNull() }

    private const val NO_ERROR = 0
    private const val ERROR_NOT_SUPPORTED = 50
    private const val ERROR_EXTENDED_ERROR = 1208
    private const val RESOURCETYPE_ANY = 0
    private const val CONNECT_TEMPORARY = 0x4
    private const val MAX_PREFERRED_LENGTH = -1
    private const val CRED_TYPE_DOMAIN_PASSWORD = 2
    private const val CRED_PERSIST_LOCAL_MACHINE = 2

    override fun findConnection(remote: String): Int {
        val api = netapi ?: return ERROR_NOT_SUPPORTED
        val buffer = PointerByReference()
        try {
            // Only whether it exists matters: the USE_INFO_0 itself isn't read.
            return api.NetUseGetInfo(null, WString(remote), 0, buffer)
        } finally {
            buffer.value?.let { api.NetApiBufferFree(it) }
        }
    }

    override fun addConnection(remote: String, user: String?, password: CharArray?): Int {
        val api = mpr ?: return ERROR_NOT_SUPPORTED
        // No drive letter, so any resource type will do (IPC$ for listing shares, or a disk share).
        val resource = NetResourceW().apply {
            dwType = RESOURCETYPE_ANY
            lpRemoteName = WString(remote)
        }
        // A null password lets Windows choose; an empty one (Guest) is passed as "".
        val secret = password?.let { utf16(it, withNul = true) }
        try {
            return api.WNetAddConnection2W(resource, secret, user?.let(::WString), CONNECT_TEMPORARY)
        } finally {
            secret?.clear()
        }
    }

    override fun cancelConnection(remote: String): Int {
        val api = mpr ?: return ERROR_NOT_SUPPORTED
        return api.WNetCancelConnection2W(WString(remote), 0, false)
    }

    override fun lastProviderError(): Int {
        val api = mpr ?: return ERROR_EXTENDED_ERROR
        val code = IntByReference()
        val status = api.WNetGetLastErrorW(code, CharArray(256), 256, CharArray(256), 256)
        return if (status == NO_ERROR) code.value else ERROR_EXTENDED_ERROR
    }

    override fun shares(host: String): ShareListing {
        val api = netapi ?: return ShareListing(ERROR_NOT_SUPPORTED, emptyList())
        check(Native.POINTER_SIZE == 8) { "the SHARE_INFO_1 layout is the x64 one" }
        val buffer = PointerByReference()
        val read = IntByReference()
        val status = api.NetShareEnum(WString("\\\\$host"), 1, buffer, MAX_PREFERRED_LENGTH, read, IntByReference(), IntByReference())
        val start = buffer.value
        try {
            if (status != NO_ERROR) return ShareListing(status, emptyList())
            return ShareListing(NO_ERROR, if (start == null) emptyList() else sharesAt(start, read.value))
        } finally {
            if (start != null) api.NetApiBufferFree(start)
        }
    }

    override fun readCredential(target: String): CredentialRead {
        val api = advapi ?: return CredentialRead(ERROR_NOT_SUPPORTED, null, null)
        check(Native.POINTER_SIZE == 8) { "the CREDENTIALW layout is the x64 one" }
        val out = PointerByReference()
        if (!api.CredReadW(WString(target), CRED_TYPE_DOMAIN_PASSWORD, 0, out)) return CredentialRead(Native.getLastError(), null, null)
        val credential = out.value
        try {
            return signInAt(credential)
        } finally {
            api.CredFree(credential)
        }
    }

    override fun writeCredential(target: String, user: String, password: CharArray, comment: String): Int {
        val api = advapi ?: return ERROR_NOT_SUPPORTED
        val blob = utf16(password, withNul = false)
        try {
            val credential = CredentialW().apply {
                type = CRED_TYPE_DOMAIN_PASSWORD
                targetName = WString(target)
                this.comment = WString(comment)
                credentialBlobSize = password.size * 2
                credentialBlob = blob
                persist = CRED_PERSIST_LOCAL_MACHINE
                userName = WString(user)
            }
            return if (api.CredWriteW(credential, 0)) NO_ERROR else Native.getLastError()
        } finally {
            blob?.clear()
        }
    }

    override fun deleteCredential(target: String): Int {
        val api = advapi ?: return ERROR_NOT_SUPPORTED
        return if (api.CredDeleteW(WString(target), CRED_TYPE_DOMAIN_PASSWORD, 0)) NO_ERROR else Native.getLastError()
    }
}
