package com.skywing.desktop.automation

import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.WString
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.PointerByReference
import com.sun.jna.win32.StdCallLibrary
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.SimpleFileVisitor
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.BasicFileAttributes
import java.util.Base64

/*
 * The M4 checks that need no SkyWing (M4-PREP.md section 4). They only look: nothing here writes to Credential
 * Manager, a network drive or a share, and files are made and deleted only under the temp folder.
 */

/** What the "Drive address" field makes of what was typed: a host and, when given, a share. */
internal data class DriveAddress(val host: String, val share: String?)

/** The error table of M4-PREP.md section 3: one entry per code, with the page it was checked against. */
internal object M4Errors {
    enum class Kind { NOT_FOUND, WRONG_SIGN_IN, GUEST_BLOCKED, OLD_OR_UNSIGNED, UNREACHABLE, DROPPED, OTHER_SIGN_IN_OPEN, ACCOUNT, CANCELLED, NO_NETWORK }

    data class Code(val value: Int, val name: String, val kind: Kind, val source: String)

    private const val LOW = "Learn: System Error Codes 0-499"
    private const val MID = "Learn: System Error Codes 1000-1299"
    private const val HIGH = "Learn: System Error Codes 1300-1699"

    val codes: List<Code> = listOf(
        Code(53, "ERROR_BAD_NETPATH", Kind.NOT_FOUND, LOW),
        Code(67, "ERROR_BAD_NET_NAME", Kind.NOT_FOUND, LOW),
        Code(1203, "ERROR_NO_NET_OR_BAD_PATH", Kind.NOT_FOUND, MID),
        Code(86, "ERROR_INVALID_PASSWORD", Kind.WRONG_SIGN_IN, LOW),
        Code(1326, "ERROR_LOGON_FAILURE", Kind.WRONG_SIGN_IN, HIGH),
        Code(1244, "ERROR_NOT_AUTHENTICATED", Kind.WRONG_SIGN_IN, MID),
        // Not on Learn's 1000-1299 page; verify on a guest-only share before the dialog trusts it (M4-PREP.md section 3).
        Code(1272, "ERROR_SMB_GUEST_LOGON_BLOCKED", Kind.GUEST_BLOCKED, "Microsoft's Windows 11 24H2 NAS post (0x800704F8), unverified"),
        Code(1231, "ERROR_NETWORK_UNREACHABLE", Kind.UNREACHABLE, MID),
        Code(1232, "ERROR_HOST_UNREACHABLE", Kind.UNREACHABLE, MID),
        Code(64, "ERROR_NETNAME_DELETED", Kind.DROPPED, LOW),
        Code(59, "ERROR_UNEXP_NET_ERR", Kind.DROPPED, LOW),
        Code(240, "ERROR_VC_DISCONNECTED", Kind.DROPPED, LOW),
        Code(1219, "ERROR_SESSION_CREDENTIAL_CONFLICT", Kind.OTHER_SIGN_IN_OPEN, MID),
        Code(5, "ERROR_ACCESS_DENIED", Kind.ACCOUNT, LOW),
        Code(1327, "ERROR_ACCOUNT_RESTRICTION", Kind.ACCOUNT, HIGH),
        Code(1330, "ERROR_PASSWORD_EXPIRED", Kind.ACCOUNT, HIGH),
        Code(1331, "ERROR_ACCOUNT_DISABLED", Kind.ACCOUNT, HIGH),
        Code(1909, "ERROR_ACCOUNT_LOCKED_OUT", Kind.ACCOUNT, "Learn: System Error Codes 1700-3999"),
        Code(1385, "ERROR_LOGON_TYPE_NOT_GRANTED", Kind.ACCOUNT, HIGH),
        Code(1240, "ERROR_LOGIN_WKSTA_RESTRICTION", Kind.ACCOUNT, MID),
        Code(1223, "ERROR_CANCELLED", Kind.CANCELLED, MID),
        Code(1222, "ERROR_NO_NETWORK", Kind.NO_NETWORK, MID),
    )

    private val byValue = codes.associateBy { it.value }

    /** The kind of [value], or null for a code the table doesn't know (the dialog then shows the code as it is). */
    fun kindOf(value: Int): Kind? = byValue[value]?.kind
}

/**
 * Address cases for the "Drive address" field (plan 7.2), on the TEST-NET range 192.0.2.x, never a real address.
 * [Case.expected] null means the field refuses it.
 */
internal object M4Addresses {
    data class Case(val typed: String, val expected: DriveAddress?)

    val cases: List<Case> = listOf(
        Case("192.0.2.10", DriveAddress("192.0.2.10", null)),
        Case("  192.0.2.10  ", DriveAddress("192.0.2.10", null)),
        Case("\\\\192.0.2.10\\Videos", DriveAddress("192.0.2.10", "Videos")),
        Case("\\\\192.0.2.10\\Videos\\", DriveAddress("192.0.2.10", "Videos")),
        Case("\\\\192.0.2.10", DriveAddress("192.0.2.10", null)),
        Case("smb://192.0.2.10/Videos", DriveAddress("192.0.2.10", "Videos")),
        Case("smb://192.0.2.10", DriveAddress("192.0.2.10", null)),
        Case("mediabox", DriveAddress("mediabox", null)),
        Case("\\\\mediabox\\Videos", DriveAddress("mediabox", "Videos")),
        Case("", null),
        Case("\\\\", null),
        Case("http://192.0.2.10/Videos", null),
        Case("C:\\Videos", null),
    )
}

/** Looks for a secret in files, as stored text in UTF-8, UTF-16 (both byte orders) and Base64. Never prints it. */
internal object SecretScan {
    /** [encoding] is "unreadable" for a file the scan couldn't read: it is reported, never skipped. */
    data class Hit(val file: Path, val encoding: String)

    private const val CHUNK = 1 shl 20

    fun scan(roots: List<Path>, secret: String): List<Hit> {
        require(secret.length >= 8) { "a secret shorter than 8 characters would match by chance" }
        val patterns = patterns(secret)
        val longest = patterns.maxOf { it.second.size }
        val hits = mutableListOf<Hit>()
        for (root in roots.filter { Files.exists(it) }) {
            Files.walkFileTree(root, object : SimpleFileVisitor<Path>() {
                override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                    val found = try {
                        found(file, patterns, longest)
                    } catch (_: IOException) {
                        "unreadable"
                    }
                    if (found != null) hits += Hit(file, found)
                    return FileVisitResult.CONTINUE
                }

                override fun visitFileFailed(file: Path, exc: IOException): FileVisitResult {
                    hits += Hit(file, "unreadable")
                    return FileVisitResult.CONTINUE
                }
            })
        }
        return hits
    }

    /**
     * The encodings to look for, in the order a hit is named; Base64 in the three ways a longer blob can align it.
     * UTF-16 text around the secret also holds the other byte order's bytes, so a file can match both: the earlier
     * name wins, and either way the file is listed.
     */
    private fun patterns(secret: String): List<Pair<String, ByteArray>> {
        val bytes = secret.toByteArray(Charsets.UTF_8)
        val base64 = (0..2).map { shift ->
            val text = Base64.getEncoder().withoutPadding().encodeToString(ByteArray(shift) + bytes)
            // Drop the characters that mix in bytes before or after the secret.
            val skip = intArrayOf(0, 2, 3)[shift]
            val trim = if ((shift + bytes.size) % 3 == 0) 0 else 1
            "Base64" to text.substring(skip, text.length - trim).toByteArray(Charsets.US_ASCII)
        }
        return listOf(
            "UTF-8" to bytes,
            "UTF-16LE" to secret.toByteArray(Charsets.UTF_16LE),
            "UTF-16BE" to secret.toByteArray(Charsets.UTF_16BE),
        ) + base64
    }

    private fun found(file: Path, patterns: List<Pair<String, ByteArray>>, longest: Int): String? {
        val seen = BooleanArray(patterns.size)
        Files.newInputStream(file).use { input ->
            val buffer = ByteArray(CHUNK + longest)
            var kept = 0
            while (true) {
                val read = input.read(buffer, kept, CHUNK)
                if (read < 0) break
                val end = kept + read
                patterns.forEachIndexed { i, (_, bytes) -> if (!seen[i] && contains(buffer, end, bytes)) seen[i] = true }
                // Keep the tail, so a secret across two chunks is still found.
                kept = minOf(longest - 1, end)
                System.arraycopy(buffer, end - kept, buffer, 0, kept)
            }
        }
        return patterns.indices.firstOrNull { seen[it] }?.let { patterns[it].first }
    }

    private fun contains(buffer: ByteArray, end: Int, bytes: ByteArray): Boolean {
        outer@ for (start in 0..end - bytes.size) {
            for (j in bytes.indices) if (buffer[start + j] != bytes[j]) continue@outer
            return true
        }
        return false
    }
}

/** A clip copied deep enough for a path of 300+ characters (prompt item 7), only ever under the temp folder. */
internal object LongPathFixture {
    private val temp: Path get() = Paths.get(System.getProperty("java.io.tmpdir")).toAbsolutePath().normalize()

    private fun requireUnderTemp(path: Path) =
        require(path.toAbsolutePath().normalize().startsWith(temp)) { "the fixture only works under the temp folder" }

    fun make(under: Path, clip: Path, minLength: Int): Path {
        requireUnderTemp(under)
        var folder = under.toAbsolutePath().normalize()
        var level = 0
        while (folder.resolve(clip.fileName).toString().length < minLength) {
            level++
            folder = folder.resolve("skywing-long-path-level-%02d".format(level))
        }
        Files.createDirectories(folder)
        return Files.copy(clip, folder.resolve(clip.fileName), StandardCopyOption.REPLACE_EXISTING)
    }

    /** The same file on this PC's read-only loopback share, or null for a path that isn't on a drive letter. */
    fun loopback(localPath: String): String? {
        val match = Regex("""^([A-Za-z]):\\(.*)$""").matchEntire(localPath) ?: return null
        return "\\\\localhost\\" + match.groupValues[1].uppercase() + "$\\" + match.groupValues[2]
    }

    fun delete(root: Path) {
        requireUnderTemp(root)
        if (!Files.exists(root)) return
        Files.walk(root).use { paths -> paths.sorted(Comparator.reverseOrder()).forEach(Files::delete) }
    }
}

/** Reads one Credential Manager entry (CredReadW, CredFree); never the password. */
internal object CredentialProbe {
    data class Entry(val target: String, val type: Int, val persist: Int, val userName: String?)

    @Suppress("FunctionName")
    private interface Advapi32 : StdCallLibrary {
        fun CredReadW(target: WString, type: Int, flags: Int, credential: PointerByReference): Boolean
        fun CredFree(buffer: Pointer)
    }

    private val advapi by lazy { Native.load("advapi32", Advapi32::class.java) }
    private const val GENERIC = 1
    private const val DOMAIN_PASSWORD = 2
    private const val ERROR_NOT_FOUND = 1168

    /** The entry for [target] as a generic or a Windows (domain password) credential, or null when there is none. */
    fun find(target: String): Entry? {
        check(Native.POINTER_SIZE == 8) { "the CREDENTIALW offsets are the x64 ones" }
        for (type in listOf(GENERIC, DOMAIN_PASSWORD)) {
            val out = PointerByReference()
            if (!advapi.CredReadW(WString(target), type, 0, out)) {
                val error = Native.getLastError()
                if (error == ERROR_NOT_FOUND) continue
                error("CredReadW failed with $error")
            }
            val credential = out.value
            try {
                // x64 CREDENTIALW: Type 4, TargetName 8, Persist 48, UserName 72 (M4-PREP.md section 4).
                return Entry(
                    target = credential.getPointer(8)?.getWideString(0) ?: target,
                    type = credential.getInt(4),
                    persist = credential.getInt(48),
                    userName = credential.getPointer(72)?.getWideString(0),
                )
            } finally {
                advapi.CredFree(credential)
            }
        }
        return null
    }
}

/** This user's network connections (NetUseEnum level 0). Print only how many: the names are the owner's drives. */
internal object NetUses {
    data class Use(val local: String?, val remote: String)

    @Suppress("FunctionName")
    private interface Netapi32 : StdCallLibrary {
        fun NetUseEnum(server: WString?, level: Int, buffer: PointerByReference, preferredMax: Int, read: IntByReference, total: IntByReference, resume: IntByReference): Int
        fun NetApiBufferFree(buffer: Pointer): Int
    }

    private val netapi by lazy { Native.load("netapi32", Netapi32::class.java) }
    private const val MAX_PREFERRED_LENGTH = -1
    private const val USE_INFO_0 = 16

    fun list(): List<Use> {
        check(Native.POINTER_SIZE == 8) { "USE_INFO_0 is 16 bytes on x64" }
        val buffer = PointerByReference()
        val read = IntByReference()
        val status = netapi.NetUseEnum(null, 0, buffer, MAX_PREFERRED_LENGTH, read, IntByReference(), IntByReference())
        check(status == 0) { "NetUseEnum failed with $status" }
        val start = buffer.value ?: return emptyList()
        try {
            return (0 until read.value).map { i ->
                val local = start.getPointer(i.toLong() * USE_INFO_0)?.getWideString(0)
                Use(local?.ifEmpty { null }, start.getPointer(i.toLong() * USE_INFO_0 + 8)?.getWideString(0).orEmpty())
            }
        } finally {
            netapi.NetApiBufferFree(start)
        }
    }
}
