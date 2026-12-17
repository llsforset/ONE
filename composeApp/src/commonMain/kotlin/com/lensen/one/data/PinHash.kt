package com.lensen.one.data

/**
 * 解锁密码、保护密码在本机不存明文，存的是「安全随机盐 + 两万轮 SHA-256」的哈希（格式 salt$hash，都是十六进制）：
 * 拿到手机里文件的人也只能一下一下地试。计算放在后台线程做（见调用方）
 */
object PinHash {
    private const val LEGACY_ROUNDS = 20_000
    private const val ROUNDS = 100_000
    private const val V2_PREFIX = "v2\$"
    private const val SALT_BYTES = 16
    private const val MAX_PIN_BYTES = 55 - SALT_BYTES
    private val DUMMY_SALT = ByteArray(SALT_BYTES)

    fun hash(pin: String): String {
        val pinBytes = pin.encodeToByteArray()
        require(pinBytes.size <= MAX_PIN_BYTES) { "PIN 过长" }
        val salt = secureRandomBytes(SALT_BYTES)
        return V2_PREFIX + salt.toHex() + "\$" + stretch(salt, pinBytes, ROUNDS).toHex()
    }

    fun verify(stored: String?, pin: String): Boolean {
        val pinBytes = pin.encodeToByteArray()
        if (stored == null || pinBytes.size > MAX_PIN_BYTES) {
            dummyStretch(pinBytes, ROUNDS)
            return false
        }
        val isV2 = stored.startsWith(V2_PREFIX)
        val body = if (isV2) stored.removePrefix(V2_PREFIX) else stored
        val rounds = if (isV2) ROUNDS else LEGACY_ROUNDS
        val sep = body.indexOf('$')
        if (sep <= 0 || sep >= body.length - 1) {
            dummyStretch(pinBytes, rounds)
            return false
        }
        val salt = body.substring(0, sep).hexToBytesOrNull()
        val expected = body.substring(sep + 1).hexToBytesOrNull()
        if (salt == null || expected == null || salt.size + pinBytes.size > 55) {
            dummyStretch(pinBytes, rounds)
            return false
        }
        return constantTimeEquals(stretch(salt, pinBytes, rounds), expected)
    }

    /** 恒定耗时占位哈希：即便未设置保护密码或提前命中解锁密码，也跑满相同轮数，避免侧信道时间差 */
    private fun dummyStretch(pinBytes: ByteArray, rounds: Int) {
        stretch(DUMMY_SALT, pinBytes.copyOf(pinBytes.size.coerceAtMost(MAX_PIN_BYTES)), rounds)
    }

    private fun stretch(salt: ByteArray, pinBytes: ByteArray, rounds: Int): ByteArray {
        var value = Sha256.digest(salt + pinBytes)
        repeat(rounds) { value = Sha256.digest(value) }
        return value
    }

    private fun constantTimeEquals(a: ByteArray, b: ByteArray): Boolean {
        val maxLen = maxOf(a.size, b.size)
        var diff = a.size xor b.size
        for (i in 0 until maxLen) {
            val av = if (i < a.size) a[i].toInt() and 0xff else 0
            val bv = if (i < b.size) b[i].toInt() and 0xff else 0
            diff = diff or (av xor bv)
        }
        return diff == 0
    }

    private fun ByteArray.toHex(): String {
        val out = StringBuilder(size * 2)
        for (b in this) {
            val v = b.toInt() and 0xff
            out.append(HEX[v ushr 4]).append(HEX[v and 0x0f])
        }
        return out.toString()
    }

    private fun String.hexToBytesOrNull(): ByteArray? {
        if (isEmpty() || length % 2 != 0) return null
        val out = ByteArray(length / 2)
        for (i in out.indices) {
            val hi = hexDigit(this[i * 2])
            val lo = hexDigit(this[i * 2 + 1])
            if (hi < 0 || lo < 0) return null
            out[i] = ((hi shl 4) or lo).toByte()
        }
        return out
    }

    private fun hexDigit(c: Char): Int = when (c) {
        in '0'..'9' -> c - '0'
        in 'a'..'f' -> c - 'a' + 10
        in 'A'..'F' -> c - 'A' + 10
        else -> -1
    }

    private const val HEX = "0123456789abcdef"
}

/**
 * SHA-256，纯 Kotlin。只处理 55 字节以内的输入（加盐的密码、上一轮的 32 字节摘要都这么长）：
 * 填充之后正好一块，不用分块也不用算长度
 */
internal object Sha256 {
    private val K = intArrayOf(
        0x428a2f98, 0x71374491, 0xb5c0fbcf.toInt(), 0xe9b5dba5.toInt(), 0x3956c25b, 0x59f111f1, 0x923f82a4.toInt(), 0xab1c5ed5.toInt(),
        0xd807aa98.toInt(), 0x12835b01, 0x243185be, 0x550c7dc3, 0x72be5d74, 0x80deb1fe.toInt(), 0x9bdc06a7.toInt(), 0xc19bf174.toInt(),
        0xe49b69c1.toInt(), 0xefbe4786.toInt(), 0x0fc19dc6, 0x240ca1cc, 0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da,
        0x983e5152.toInt(), 0xa831c66d.toInt(), 0xb00327c8.toInt(), 0xbf597fc7.toInt(), 0xc6e00bf3.toInt(), 0xd5a79147.toInt(), 0x06ca6351, 0x14292967,
        0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13, 0x650a7354, 0x766a0abb, 0x81c2c92e.toInt(), 0x92722c85.toInt(),
        0xa2bfe8a1.toInt(), 0xa81a664b.toInt(), 0xc24b8b70.toInt(), 0xc76c51a3.toInt(), 0xd192e819.toInt(), 0xd6990624.toInt(), 0xf40e3585.toInt(), 0x106aa070,
        0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5, 0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3,
        0x748f82ee, 0x78a5636f, 0x84c87814.toInt(), 0x8cc70208.toInt(), 0x90befffa.toInt(), 0xa4506ceb.toInt(), 0xbef9a3f7.toInt(), 0xc67178f2.toInt(),
    )

    /** 循环右移 n 位 */
    private fun rotr(x: Int, n: Int): Int = (x ushr n) or (x shl (32 - n))

    fun digest(input: ByteArray): ByteArray {
        require(input.size <= 55) { "SHA-256 这里只处理 55 字节以内的输入" }
        val block = ByteArray(64)
        input.copyInto(block)
        block[input.size] = 0x80.toByte()
        // 最后 8 字节是输入的比特长度（大端）
        val bits = input.size.toLong() * 8
        for (i in 0 until 8) block[63 - i] = (bits ushr (8 * i)).toByte()

        var h0 = 0x6a09e667
        var h1 = 0xbb67ae85.toInt()
        var h2 = 0x3c6ef372
        var h3 = 0xa54ff53a.toInt()
        var h4 = 0x510e527f
        var h5 = 0x9b05688c.toInt()
        var h6 = 0x1f83d9ab
        var h7 = 0x5be0cd19

        val w = IntArray(64)
        for (i in 0 until 16) {
            val p = i * 4
            w[i] = (block[p].toInt() and 0xff shl 24) or (block[p + 1].toInt() and 0xff shl 16) or
                (block[p + 2].toInt() and 0xff shl 8) or (block[p + 3].toInt() and 0xff)
        }
        for (i in 16 until 64) {
            val s0 = rotr(w[i - 15], 7) xor rotr(w[i - 15], 18) xor (w[i - 15] ushr 3)
            val s1 = rotr(w[i - 2], 17) xor rotr(w[i - 2], 19) xor (w[i - 2] ushr 10)
            w[i] = w[i - 16] + s0 + w[i - 7] + s1
        }

        for (i in 0 until 64) {
            val s1 = rotr(h4, 6) xor rotr(h4, 11) xor rotr(h4, 25)
            val ch = (h4 and h5) or (h4.inv() and h6)
            val t1 = h7 + s1 + ch + K[i] + w[i]
            val s0 = rotr(h0, 2) xor rotr(h0, 13) xor rotr(h0, 22)
            val maj = (h0 and h1) xor (h0 and h2) xor (h1 and h2)
            val t2 = s0 + maj
            h7 = h6
            h6 = h5
            h5 = h4
            h4 = h3 + t1
            h3 = h2
            h2 = h1
            h1 = h0
            h0 = t1 + t2
        }

        // 这一轮的结果再加回开始的八个值
        val out = ByteArray(32)
        intArrayOf(
            h0 + 0x6a09e667, h1 + 0xbb67ae85.toInt(), h2 + 0x3c6ef372, h3 + 0xa54ff53a.toInt(),
            h4 + 0x510e527f, h5 + 0x9b05688c.toInt(), h6 + 0x1f83d9ab, h7 + 0x5be0cd19.toInt(),
        ).forEachIndexed { i, value ->
            val p = i * 4
            out[p] = (value ushr 24).toByte()
            out[p + 1] = (value ushr 16).toByte()
            out[p + 2] = (value ushr 8).toByte()
            out[p + 3] = value.toByte()
        }
        return out
    }
}
