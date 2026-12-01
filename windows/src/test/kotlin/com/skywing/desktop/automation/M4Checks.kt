package com.skywing.desktop.automation

import com.skywing.desktop.network.DriveAddress
import com.skywing.desktop.network.SmbErrors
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

/** The error table of M4-PREP.md section 3 lives in main ([SmbErrors]); this keeps the checks' old name for it. */
internal object M4Errors {
    val codes: List<SmbErrors.Code> get() = SmbErrors.codes

    fun kindOf(value: Int): SmbErrors.Kind? = SmbErrors.kindOf(value)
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
        Case("\\\\192.0.2.10\\Videos\\Films", DriveAddress("192.0.2.10", "Videos")),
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
