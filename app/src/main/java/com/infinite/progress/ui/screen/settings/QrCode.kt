package com.infinite.progress.ui.screen.settings

/**
 * 极简纯 Kotlin 二维码（QR Code Model 2）编码器：Byte 模式、纠错等级 L、版本 1~5 自动选择。
 * 只用来把局域网分享地址画到 Compose Canvas，不依赖任何第三方库。
 */
internal object QrCode {
    // 各版本 L 级：总码字数 / 数据码字数（版本 1..5）
    private val TOTAL_CODEWORDS = intArrayOf(0, 26, 44, 70, 100, 134)
    private val DATA_CODEWORDS = intArrayOf(0, 19, 34, 55, 80, 108)

    private val GF_EXP = IntArray(512)
    private val GF_LOG = IntArray(256)

    init {
        var x = 1
        for (i in 0 until 255) {
            GF_EXP[i] = x
            GF_LOG[x] = i
            x = x shl 1
            if (x and 0x100 != 0) x = x xor 0x11D
        }
        for (i in 255 until 512) GF_EXP[i] = GF_EXP[i - 255]
    }

    /** 返回 size×size 的模块矩阵（true = 黑块）。 */
    fun encode(text: String): Array<BooleanArray> {
        val bytes = text.toByteArray(Charsets.UTF_8)
        var version = 1
        while (version <= 5 && bytes.size > DATA_CODEWORDS[version] - 2) version++
        require(version <= 5) { "二维码内容太长" }
        return encodeVersion(bytes, version)
    }

    private fun encodeVersion(bytes: ByteArray, version: Int): Array<BooleanArray> {
        val total = TOTAL_CODEWORDS[version]
        val dataCount = DATA_CODEWORDS[version]
        val data = buildDataCodewords(bytes, dataCount)
        val ecc = reedSolomon(data, total - dataCount)
        val codewords = data + ecc

        val size = 17 + version * 4
        val modules = Array(size) { BooleanArray(size) }
        val isFunction = Array(size) { BooleanArray(size) }

        fun setFunction(x: Int, y: Int, dark: Boolean) {
            if (x < 0 || y < 0 || x >= size || y >= size) return
            modules[y][x] = dark
            isFunction[y][x] = true
        }

        // 三个定位图案（含白色分隔圈）
        fun drawFinder(cx: Int, cy: Int) {
            for (dy in -4..4) for (dx in -4..4) {
                val dist = maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy))
                setFunction(cx + dx, cy + dy, dist != 2 && dist != 4)
            }
        }
        drawFinder(3, 3)
        drawFinder(size - 4, 3)
        drawFinder(3, size - 4)

        // 定时图样
        for (i in 8 until size - 8) {
            setFunction(i, 6, i % 2 == 0)
            setFunction(6, i, i % 2 == 0)
        }

        // 对齐图案（版本 2+ 只有右下角一个）
        if (version >= 2) {
            val c = size - 7
            for (dy in -2..2) for (dx in -2..2) {
                setFunction(c + dx, c + dy, maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy)) != 1)
            }
        }

        // 格式信息：纠错等级 L = 01，掩码 0
        val dataBits = 0b01 shl 3
        var rem = dataBits
        repeat(10) { rem = (rem shl 1) xor (((rem ushr 9) and 1) * 0x537) }
        val fmt = ((dataBits shl 10) or rem) xor 0x5412
        fun getBit(v: Int, i: Int) = ((v ushr i) and 1) != 0
        for (i in 0..5) setFunction(8, i, getBit(fmt, i))
        setFunction(8, 7, getBit(fmt, 6))
        setFunction(8, 8, getBit(fmt, 7))
        setFunction(7, 8, getBit(fmt, 8))
        for (i in 9 until 15) setFunction(14 - i, 8, getBit(fmt, i))
        for (i in 0 until 8) setFunction(size - 1 - i, 8, getBit(fmt, i))
        for (i in 8 until 15) setFunction(8, size - 15 + i, getBit(fmt, i))
        setFunction(8, size - 8, true)

        // 数据码字：从右下角起，两条一列蛇形填充
        var bitIndex = 0
        val bitCount = codewords.size * 8
        var right = size - 1
        while (right >= 1) {
            if (right == 6) right = 5
            for (vert in 0 until size) {
                for (j in 0 until 2) {
                    val x = right - j
                    val upward = ((right + 1) and 2) == 0
                    val y = if (upward) size - 1 - vert else vert
                    if (!isFunction[y][x] && bitIndex < bitCount) {
                        val v = codewords[bitIndex ushr 3]
                        modules[y][x] = ((v ushr (7 - (bitIndex and 7))) and 1) == 1
                        bitIndex++
                    }
                }
            }
            right -= 2
        }

        // 掩码 0：(x + y) % 2 == 0 的模块取反
        for (y in 0 until size) for (x in 0 until size) {
            if (!isFunction[y][x] && (x + y) % 2 == 0) modules[y][x] = !modules[y][x]
        }
        return modules
    }

    private fun buildDataCodewords(bytes: ByteArray, capacity: Int): IntArray {
        val bits = ArrayList<Int>()
        fun add(value: Int, len: Int) {
            for (i in len - 1 downTo 0) bits.add((value ushr i) and 1)
        }
        add(0b0100, 4) // Byte 模式
        add(bytes.size, 8) // 版本 1~9 的字符计数为 8 位
        for (b in bytes) add(b.toInt() and 0xFF, 8)
        repeat(minOf(4, capacity * 8 - bits.size)) { bits.add(0) }
        while (bits.size % 8 != 0) bits.add(0)

        val out = ArrayList<Int>()
        var i = 0
        while (i < bits.size) {
            var v = 0
            for (j in 0 until 8) v = (v shl 1) or bits[i + j]
            out.add(v)
            i += 8
        }
        var pad = 0
        while (out.size < capacity) {
            out.add(if (pad % 2 == 0) 0xEC else 0x11)
            pad++
        }
        return out.toIntArray()
    }

    private fun gfMul(a: Int, b: Int): Int {
        if (a == 0 || b == 0) return 0
        return GF_EXP[GF_LOG[a] + GF_LOG[b]]
    }

    /** 生成 x^degree + ... 的生成多项式（去掉最高次系数 1）。 */
    private fun rsGenerator(degree: Int): IntArray {
        var poly = intArrayOf(1)
        for (i in 0 until degree) {
            val next = IntArray(poly.size + 1)
            for (j in poly.indices) {
                next[j] = next[j] xor poly[j]
                next[j + 1] = next[j + 1] xor gfMul(poly[j], GF_EXP[i])
            }
            poly = next
        }
        return poly.copyOfRange(1, poly.size)
    }

    private fun reedSolomon(data: IntArray, degree: Int): IntArray {
        val gen = rsGenerator(degree)
        val rem = IntArray(degree)
        for (b in data) {
            val factor = b xor rem[0]
            for (i in 0 until degree - 1) rem[i] = rem[i + 1] xor gfMul(gen[i], factor)
            rem[degree - 1] = gfMul(gen[degree - 1], factor)
        }
        return rem
    }
}
