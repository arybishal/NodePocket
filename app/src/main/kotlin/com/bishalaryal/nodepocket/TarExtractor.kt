package com.bishalaryal.nodepocket

import android.system.Os
import android.system.OsConstants
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.zip.GZIPInputStream

/**
 * Minimal, safe ustar/GNU/pax tar.gz extractor for the Alpine minirootfs.
 *
 * Safety rules (zip-slip class):
 *  - entry names must normalize to a path inside the destination;
 *  - absolute entry names and ".." escapes are rejected;
 *  - file/dir entries are written only when their canonical parent stays
 *    inside the destination (a previously planted symlink cannot redirect
 *    a later write outside);
 *  - symlink entries are created verbatim (Alpine needs absolute guest
 *    symlinks such as /usr/bin/yes -> /bin/busybox; they are only ever
 *    resolved inside the PRoot guest, never followed by host writes
 *    because of the canonical-parent check above);
 *  - hardlink targets must normalize inside the destination;
 *  - entry count and total extracted size are capped.
 */
object TarExtractor {

    const val MAX_ENTRIES = 20000
    const val MAX_TOTAL_BYTES = 1024L * 1024 * 1024 // 1 GiB

    /** Pure path check, unit-testable: returns the safe relative path or null. */
    fun safeRelativePath(name: String): String? {
        var n = name.replace('\\', '/')
        while (n.startsWith("./")) n = n.substring(2)
        if (n.isEmpty() || n == ".") return ""
        if (n.startsWith("/")) return null
        val parts = ArrayList<String>()
        for (p in n.split('/')) {
            when {
                p.isEmpty() || p == "." -> {}
                p == ".." -> {
                    if (parts.isEmpty()) return null
                    parts.removeAt(parts.size - 1)
                }
                else -> parts.add(p)
            }
        }
        return parts.joinToString("/")
    }

    fun extract(tarGz: File, destDir: File, onProgress: (Int) -> Unit = {}) {
        destDir.mkdirs()
        val destCanon = destDir.canonicalFile
        var entries = 0
        var total = 0L
        var longName: String? = null
        var paxPath: String? = null
        GZIPInputStream(BufferedInputStream(FileInputStream(tarGz))).use { gz ->
            val header = ByteArray(512)
            while (true) {
                if (!readFully(gz, header)) break
                if (header.all { it == 0.toByte() }) break
                val name = longName ?: paxPath ?: tarString(header, 0, 100)
                val prefix = tarString(header, 345, 155)
                val fullName = if (longName == null && paxPath == null && prefix.isNotEmpty())
                    "$prefix/$name" else name
                longName = null; paxPath = null
                val size = tarOctal(header, 124, 12)
                val mode = tarOctal(header, 100, 8).toInt()
                val type = header[156].toInt().toChar()
                val linkName = tarString(header, 157, 100)
                entries++
                if (entries > MAX_ENTRIES) throw IOException("Archive has too many files")
                when (type) {
                    'L' -> { longName = readText(gz, size).trimEnd('\u0000') }
                    'x', 'g' -> {
                        val text = readText(gz, size)
                        if (type == 'x') paxPath = parsePaxPath(text)
                    }
                    '5' -> { // directory
                        val rel = safeRelativePath(fullName)
                            ?: throw IOException("Unsafe path in archive: $fullName")
                        if (rel.isNotEmpty()) {
                            val dir = File(destDir, rel)
                            checkParentInside(destCanon, dir)
                            dir.mkdirs()
                            setMode(dir, mode)
                        }
                        skip(gz, size)
                    }
                    '2' -> { // symlink, created verbatim for the guest
                        val rel = safeRelativePath(fullName)
                            ?: throw IOException("Unsafe path in archive: $fullName")
                        if (rel.isNotEmpty()) {
                            val link = File(destDir, rel)
                            checkParentInside(destCanon, link)
                            link.parentFile?.mkdirs()
                            if (link.exists() || isSymlink(link)) link.delete()
                            Os.symlink(linkName, link.absolutePath)
                        }
                        skip(gz, size)
                    }
                    '1' -> { // hardlink
                        val rel = safeRelativePath(fullName)
                            ?: throw IOException("Unsafe path in archive: $fullName")
                        val targetRel = safeRelativePath(linkName)
                            ?: throw IOException("Unsafe hardlink target: $linkName")
                        if (rel.isNotEmpty() && targetRel.isNotEmpty()) {
                            val link = File(destDir, rel)
                            val target = File(destDir, targetRel)
                            checkParentInside(destCanon, link)
                            link.parentFile?.mkdirs()
                            if (link.exists() || isSymlink(link)) link.delete()
                            try {
                                Os.link(target.absolutePath, link.absolutePath)
                            } catch (e: Exception) {
                                if (target.isFile) target.copyTo(link, overwrite = true)
                            }
                            setMode(link, mode)
                        }
                        skip(gz, size)
                    }
                    '0', '\u0000' -> { // regular file
                        val rel = safeRelativePath(fullName)
                            ?: throw IOException("Unsafe path in archive: $fullName")
                        total += size
                        if (total > MAX_TOTAL_BYTES) throw IOException("Archive is too large")
                        if (rel.isEmpty()) { skip(gz, size); continue }
                        val out = File(destDir, rel)
                        checkParentInside(destCanon, out)
                        out.parentFile?.mkdirs()
                        if (isSymlink(out)) out.delete()
                        FileOutputStream(out).use { fos -> copyBytes(gz, fos, size) }
                        skipPadding(gz, size)
                        setMode(out, mode)
                    }
                    else -> skip(gz, size) // devices/fifos etc: skip, PRoot binds /dev
                }
                if (entries % 50 == 0) onProgress(entries)
            }
        }
        onProgress(entries)
    }

    private fun isSymlink(f: File): Boolean = try {
        (Os.lstat(f.absolutePath).st_mode and OsConstants.S_IFMT) == OsConstants.S_IFLNK
    } catch (e: Exception) { false }

    private fun checkParentInside(destCanon: File, target: File) {
        val parent = target.absoluteFile.parentFile ?: return
        // Walk up to the deepest existing ancestor and canonicalize it, so a
        // symlinked component planted by an earlier entry is resolved.
        var cur: File? = parent
        while (cur != null && !cur.exists() && !isSymlink(cur)) cur = cur.parentFile
        if (cur == null) throw IOException("Unsafe path: ${target.path}")
        val canon = cur.canonicalFile
        if (canon.path != destCanon.path && !canon.path.startsWith(destCanon.path + "/")) {
            throw IOException("Archive entry escapes destination: ${target.path}")
        }
    }

    private fun setMode(f: File, mode: Int) {
        if (mode == 0) return
        try { Os.chmod(f.absolutePath, mode and 0x1FF) } catch (e: Exception) { /* best effort */ }
    }

    private fun tarString(b: ByteArray, off: Int, len: Int): String {
        var end = off
        while (end < off + len && b[end] != 0.toByte()) end++
        return String(b, off, end - off, Charsets.UTF_8)
    }

    private fun tarOctal(b: ByteArray, off: Int, len: Int): Long {
        // GNU base-256 encoding for large values
        if (b[off].toInt() and 0x80 != 0) {
            var v = (b[off].toInt() and 0x7F).toLong()
            for (i in off + 1 until off + len) v = (v shl 8) or (b[i].toInt() and 0xFF).toLong()
            return v
        }
        val s = tarString(b, off, len).trim()
        return if (s.isEmpty()) 0 else s.toLong(8)
    }

    private fun parsePaxPath(text: String): String? {
        var i = 0
        while (i < text.length) {
            val sp = text.indexOf(' ', i)
            if (sp < 0) break
            val recLen = text.substring(i, sp).toIntOrNull() ?: break
            if (recLen <= 0 || i + recLen > text.length) break
            val rec = text.substring(sp + 1, i + recLen).trimEnd('\n')
            if (rec.startsWith("path=")) return rec.substring(5)
            i += recLen
        }
        return null
    }

    private fun readFully(ins: InputStream, buf: ByteArray): Boolean {
        var got = 0
        while (got < buf.size) {
            val r = ins.read(buf, got, buf.size - got)
            if (r < 0) return got > 0
            got += r
        }
        return true
    }

    private fun copyBytes(ins: InputStream, out: FileOutputStream, size: Long) {
        var left = size
        val buf = ByteArray(64 * 1024)
        while (left > 0) {
            val r = ins.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
            if (r < 0) throw IOException("Archive ended early")
            out.write(buf, 0, r)
            left -= r
        }
    }

    private fun readText(ins: InputStream, size: Long): String {
        val bytes = ByteArray(size.toInt())
        var got = 0
        while (got < bytes.size) {
            val r = ins.read(bytes, got, bytes.size - got)
            if (r < 0) throw IOException("Archive ended early")
            got += r
        }
        skipPadding(ins, size)
        return String(bytes, Charsets.UTF_8)
    }

    private fun skip(ins: InputStream, size: Long) {
        var left = size + padding(size)
        val buf = ByteArray(64 * 1024)
        while (left > 0) {
            val r = ins.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
            if (r < 0) return
            left -= r
        }
    }

    private fun skipPadding(ins: InputStream, size: Long) {
        var left = padding(size)
        while (left > 0) {
            val r = ins.read(ByteArray(left.toInt()), 0, left.toInt())
            if (r < 0) return
            left -= r
        }
    }

    private fun padding(size: Long): Long = (512 - (size % 512)) % 512
}
