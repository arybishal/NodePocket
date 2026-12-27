package com.bishalaryal.nodepocket

/**
 * Minimal QR encoder (byte mode, error-correction level M, versions 1-6),
 * written for NodePocket so the app keeps zero dependencies. A public link
 * is well under the version-6 byte capacity (106 bytes). Fixed mask 0 is
 * used; the format information declares it, so scanners decode normally.
 * Returns a square module matrix, true = dark module, without quiet zone.
 */
object QrCode {

    // version -> (ec codewords per block, number of blocks, data codewords)
    private val TABLE = mapOf(
        1 to Triple(10, 1, 16),
        2 to Triple(16, 1, 28),
        3 to Triple(26, 1, 44),
        4 to Triple(18, 2, 64),
        5 to Triple(24, 2, 86),
        6 to Triple(16, 4, 108)
    )
    private val ALIGN = mapOf(
        2 to intArrayOf(6, 18), 3 to intArrayOf(6, 22), 4 to intArrayOf(6, 26),
        5 to intArrayOf(6, 30), 6 to intArrayOf(6, 34)
    )
    // Format information strings for EC level M, masks 0..7 (15 bits each).
    private val FORMAT_M = intArrayOf(
        0x5412, 0x5125, 0x5E7C, 0x5B4B, 0x45F9, 0x40CE, 0x4F97, 0x4AA0
    )
    private const val MASK = 0

    fun encode(text: String): Array<BooleanArray>? {
        val bytes = text.toByteArray(Charsets.UTF_8)
        val version = (1..6).firstOrNull { v ->
            val dataCw = TABLE.getValue(v).third
            4 + 8 + bytes.size * 8 <= dataCw * 8
        } ?: return null
        val (ecPerBlock, blocks, dataCw) = TABLE.getValue(version)

        // Bitstream: byte mode, length, data, terminator, pad to byte, pad bytes.
        val bits = ArrayList<Boolean>()
        fun push(value: Int, count: Int) {
            for (i in count - 1 downTo 0) bits.add(((value shr i) and 1) == 1)
        }
        push(0b0100, 4)
        push(bytes.size, 8)
        for (b in bytes) push(b.toInt() and 0xFF, 8)
        val capacity = dataCw * 8
        repeat(minOf(4, capacity - bits.size)) { bits.add(false) }
        while (bits.size % 8 != 0) bits.add(false)
        var pad = 0xEC
        while (bits.size < capacity) {
            push(pad, 8)
            pad = if (pad == 0xEC) 0x11 else 0xEC
        }
        val data = IntArray(dataCw)
        for (i in 0 until dataCw) {
            var v = 0
            for (j in 0 until 8) v = (v shl 1) or (if (bits[i * 8 + j]) 1 else 0)
            data[i] = v
        }

        // Split into blocks, Reed-Solomon EC per block, interleave.
        val perBlock = dataCw / blocks
        val dataBlocks = (0 until blocks).map { b ->
            data.copyOfRange(b * perBlock, (b + 1) * perBlock)
        }
        val ecBlocks = dataBlocks.map { reedSolomon(it, ecPerBlock) }
        val finalBits = ArrayList<Boolean>()
        fun pushByte(v: Int) { for (i in 7 downTo 0) finalBits.add(((v shr i) and 1) == 1) }
        for (i in 0 until perBlock) for (b in 0 until blocks) pushByte(dataBlocks[b][i])
        for (i in 0 until ecPerBlock) for (b in 0 until blocks) pushByte(ecBlocks[b][i])
        val remainder = if (version == 1) 0 else 7
        repeat(remainder) { finalBits.add(false) }

        return drawMatrix(version, finalBits)
    }

    // ------------------------------------------------------- Reed-Solomon

    private val EXP = IntArray(512)
    private val LOG = IntArray(256)

    init {
        var x = 1
        for (i in 0 until 255) {
            EXP[i] = x; LOG[x] = i
            x = x shl 1
            if (x and 0x100 != 0) x = x xor 0x11D
        }
        for (i in 255 until 512) EXP[i] = EXP[i - 255]
    }

    private fun mul(a: Int, b: Int): Int =
        if (a == 0 || b == 0) 0 else EXP[LOG[a] + LOG[b]]

    private fun reedSolomon(data: IntArray, ecCount: Int): IntArray {
        // Generator polynomial coefficients (highest degree first, leading 1 dropped).
        var gen = intArrayOf(1)
        for (i in 0 until ecCount) {
            val next = IntArray(gen.size + 1)
            for (j in gen.indices) {
                next[j] = next[j] xor mul(gen[j], EXP[i])
                next[j + 1] = next[j + 1] xor gen[j]
            }
            gen = next
        }
        val result = IntArray(ecCount)
        for (d in data) {
            val factor = d xor result[0]
            System.arraycopy(result, 1, result, 0, ecCount - 1)
            result[ecCount - 1] = 0
            if (factor != 0) {
                for (j in 0 until ecCount) {
                    result[j] = result[j] xor mul(gen[ecCount - 1 - j], factor)
                }
            }
        }
        return result
    }

    // ------------------------------------------------------------ matrix

    private fun drawMatrix(version: Int, bits: List<Boolean>): Array<BooleanArray> {
        val size = version * 4 + 17
        val m = Array(size) { BooleanArray(size) }
        val used = Array(size) { BooleanArray(size) }
        fun set(x: Int, y: Int, dark: Boolean) {
            if (x in 0 until size && y in 0 until size) {
                m[y][x] = dark; used[y][x] = true
            }
        }
        fun finder(cx: Int, cy: Int) {
            for (dy in -4..4) for (dx in -4..4) {
                val dist = maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy))
                set(cx + dx, cy + dy, dist != 2 && dist != 4)
            }
        }
        finder(3, 3); finder(size - 4, 3); finder(3, size - 4)
        // Timing patterns.
        for (i in 8 until size - 8) {
            set(i, 6, i % 2 == 0)
            set(6, i, i % 2 == 0)
        }
        // Alignment patterns (skip the three finder corners).
        val centers = ALIGN[version]
        if (centers != null) {
            for (cy in centers) for (cx in centers) {
                val nearFinder = (cx == centers.first() && cy == centers.first()) ||
                    (cx == centers.last() && cy == centers.first()) ||
                    (cx == centers.first() && cy == centers.last())
                if (nearFinder) continue
                for (dy in -2..2) for (dx in -2..2) {
                    set(cx + dx, cy + dy, maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy)) != 1)
                }
            }
        }
        // Reserve format information areas + dark module.
        for (i in 0..8) {
            if (i != 6) { set(i, 8, false); set(8, i, false) }
        }
        for (i in 0 until 8) {
            set(size - 1 - i, 8, false)
            set(8, size - 1 - i, false)
        }
        set(8, size - 8, true) // dark module

        // Data placement: two-column zigzag from bottom-right, mask applied.
        var bitIndex = 0
        var upward = true
        var col = size - 1
        while (col > 0) {
            if (col == 6) col-- // skip timing column
            val rows = if (upward) (size - 1 downTo 0) else (0 until size)
            for (row in rows) {
                for (dx in 0..1) {
                    val x = col - dx
                    if (!used[row][x]) {
                        var dark = bitIndex < bits.size && bits[bitIndex]
                        bitIndex++
                        if ((row + x) % 2 == 0) dark = !dark // mask 0
                        m[row][x] = dark
                        used[row][x] = true
                    }
                }
            }
            col -= 2
            upward = !upward
        }

        // Format information (level M, mask 0).
        val fmt = FORMAT_M[MASK]
        fun fmtBit(i: Int) = ((fmt shr i) and 1) == 1
        for (i in 0..5) m[8][i] = fmtBit(i)
        m[8][7] = fmtBit(6)
        m[8][8] = fmtBit(7)
        m[7][8] = fmtBit(8)
        for (i in 9..14) m[14 - i][8] = fmtBit(i)
        for (i in 0..7) m[size - 1 - i][8] = fmtBit(i)
        for (i in 8..14) m[8][size - 15 + i] = fmtBit(i)
        m[size - 8][8] = true // dark module
        return m
    }
}
