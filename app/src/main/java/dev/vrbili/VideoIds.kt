// SPDX-License-Identifier: GPL-3.0-only
// Kotlin port of PiliBabel / PiliPlus lib/utils/id_utils.dart (7d4b92a), 2026-12-17.
// Only accept public video IDs or bilibili.com/video links.
package dev.vrbili

internal object VideoIds {
    private const val alphabet = "FcwAPNKTMug3GV5Lj7EJnHpWsx4tb8haYeviqBz6rkCy12mUSDQX9RdoZf"
    private const val xorCode = 23442827791579L
    private const val maxAid = 1L shl 51

    fun av2bv(aid: Long): String {
        require(aid in 1 until maxAid)
        val bytes = "BV1000000000".toCharArray()
        var index = bytes.lastIndex
        var value = (maxAid or aid) xor xorCode
        while (value > 0) {
            bytes[index--] = alphabet[(value % 58).toInt()]
            value /= 58
        }
        bytes.swap(3, 9)
        bytes.swap(4, 7)
        return bytes.concatToString()
    }

    fun bv2av(bvid: String): Long? {
        if (bvid.length != 12 || !bvid.startsWith("BV1", true)) return null
        val digits = bvid.substring(3).toCharArray()
        digits.swap(0, 6)
        digits.swap(1, 4)
        val tmp = digits.fold(0L) { n, c ->
            val digit = alphabet.indexOf(c)
            if (digit < 0) return null
            n * 58 + digit
        }
        return ((tmp and (maxAid - 1)) xor xorCode).takeIf { it > 0 && av2bv(it).drop(3) == bvid.drop(3) }
    }

    fun parse(input: String): String? {
        val id = input.trim().removePrefix("https://www.bilibili.com/video/")
            .removePrefix("https://m.bilibili.com/video/").substringBefore('?').trimEnd('/')
        val aid = if (id.startsWith("av", true)) id.drop(2).toLongOrNull() else bv2av(id)
        return aid?.takeIf { it in 1 until maxAid }?.let(::av2bv)
    }

    private fun CharArray.swap(a: Int, b: Int) {
        val old = this[a]
        this[a] = this[b]
        this[b] = old
    }
}
