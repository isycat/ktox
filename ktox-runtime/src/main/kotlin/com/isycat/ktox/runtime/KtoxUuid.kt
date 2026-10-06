package com.isycat.ktox.runtime

import kotlin.random.Random

// Kotlin's `kotlin.uuid.Uuid`, for every target ktox transpiles to: ktox binds a program's `kotlin.uuid` names here, as
// it binds its sequences (KtoxSequences.kt). A program never names this package.
//
// A Uuid holds its 128 bits as the 32 lower-case hexadecimal digits that spell them, which every target holds exactly:
// two are equal when their digits are, ordered as the digits are (the standard library's unsigned order), and hashed
// from the four 32-bit words the digits spell as the standard library hashes its two Longs. The Longs themselves are
// answered on request; a target whose Long is a double holds them only to 53 bits.

/** Kotlin's Uuid: a 128-bit universally unique identifier. */
class Uuid private constructor(
    private val hex: String,
) : Comparable<Uuid> {
    /** The 64 most significant bits (the standard library's own, which a program reaches through [toLongs]). */
    @PublishedApi
    internal val mostSignificantBits: Long
        get() = longOf(word(0), word(1))

    /** The 64 least significant bits (the standard library's own, which a program reaches through [toLongs]). */
    @PublishedApi
    internal val leastSignificantBits: Long
        get() = longOf(word(2), word(3))

    /** Hands [action] the two Longs that hold this Uuid's bits, most significant first, and answers what it answers. */
    inline fun <T> toLongs(action: (mostSignificantBits: Long, leastSignificantBits: Long) -> T): T =
        action(mostSignificantBits, leastSignificantBits)

    /** The standard form: five groups of hexadecimal digits separated by dashes, `550e8400-e29b-41d4-a716-446655440000`. */
    override fun toString(): String = toHexDashString()

    /** The standard form, as [toString] answers it. */
    fun toHexDashString(): String =
        hex.substring(0, 8) + "-" + hex.substring(8, 12) + "-" + hex.substring(12, 16) + "-" + hex.substring(16, 20) + "-" +
            hex.substring(20, 32)

    /** The 32 hexadecimal digits, without dashes. */
    fun toHexString(): String = hex

    /** The 16 bytes, most significant first. */
    fun toByteArray(): ByteArray = ByteArray(SIZE_BYTES) { index -> hexByte(hex, index * 2).toByte() }

    override fun equals(other: Any?): Boolean = other is Uuid && other.hex == hex

    // The standard library's: its two Longs xor-ed, hashed as a Long is (its two halves xor-ed).
    override fun hashCode(): Int = (word(0) xor word(2)) xor (word(1) xor word(3))

    override fun compareTo(other: Uuid): Int = hex.compareTo(other.hex)

    /** The 32-bit word at [index] (0 the most significant). */
    private fun word(index: Int): Int = hex.substring(index * 8, index * 8 + 8).toLong(16).toInt()

    companion object {
        /** The number of bytes a Uuid holds. */
        const val SIZE_BYTES: Int = 16

        /** The number of bits a Uuid holds. */
        const val SIZE_BITS: Int = 128

        /** The Uuid whose bits are all zero. */
        val NIL: Uuid = Uuid("00000000000000000000000000000000")

        /** Orders Uuids by their bits, as unsigned numbers, most significant first. */
        val LEXICAL_ORDER: Comparator<Uuid> = Comparator { a, b -> a.compareTo(b) }

        /** The Uuid of the two Longs, most significant first. */
        fun fromLongs(
            mostSignificantBits: Long,
            leastSignificantBits: Long,
        ): Uuid =
            Uuid(
                wordHex((mostSignificantBits ushr 32).toInt()) + wordHex(mostSignificantBits.toInt()) +
                    wordHex((leastSignificantBits ushr 32).toInt()) + wordHex(leastSignificantBits.toInt()),
            )

        /** The Uuid of the 16 bytes, most significant first. */
        fun fromByteArray(byteArray: ByteArray): Uuid {
            require(byteArray.size == SIZE_BYTES) {
                "Expected exactly $SIZE_BYTES bytes, but was ${byteArray.joinToString(prefix = "[", postfix = "]", limit = 32)} of size " +
                    "${byteArray.size}"
            }
            val digits = StringBuilder()
            for (byte in byteArray) digits.append(byteHex(byte.toInt() and 0xff))
            return Uuid(digits.toString())
        }

        /** The Uuid [uuidString] spells, in the standard form or as 32 hexadecimal digits, in either case. */
        fun parse(uuidString: String): Uuid =
            when (uuidString.length) {
                36 -> parseHexDash(uuidString)
                32 -> parseHex(uuidString)
                else -> throw IllegalArgumentException(
                    "Expected either a 36-char string in the standard hex-and-dash UUID format or a 32-char hexadecimal " +
                        "string, but was \"$uuidString\" of length ${uuidString.length}",
                )
            }

        /** [parse], or null where [uuidString] spells no Uuid. */
        fun parseOrNull(uuidString: String): Uuid? =
            when (uuidString.length) {
                36 -> parseHexDashOrNull(uuidString)
                32 -> parseHexOrNull(uuidString)
                else -> null
            }

        /** The Uuid [hexDashString] spells in the standard form, in either case. */
        fun parseHexDash(hexDashString: String): Uuid =
            parseHexDashOrNull(hexDashString)
                ?: throw IllegalArgumentException(
                    "Expected a 36-char string in the standard hex-and-dash UUID format, but was \"$hexDashString\"",
                )

        /** [parseHexDash], or null where [hexDashString] is not the standard form. */
        fun parseHexDashOrNull(hexDashString: String): Uuid? {
            if (hexDashString.length != 36) return null
            for (dash in DASHES) if (hexDashString[dash] != '-') return null
            return parseHexOrNull(hexDashString.replace("-", ""))
        }

        /** The Uuid [hexString] spells as 32 hexadecimal digits, in either case. */
        fun parseHex(hexString: String): Uuid =
            parseHexOrNull(hexString)
                ?: throw IllegalArgumentException("Expected a 32-char hexadecimal string, but was \"$hexString\"")

        /** [parseHex], or null where [hexString] is not 32 hexadecimal digits. */
        fun parseHexOrNull(hexString: String): Uuid? {
            if (hexString.length != 32) return null
            for (char in hexString) if (!isHexDigit(char)) return null
            return Uuid(hexString.lowercase())
        }

        /** A random Uuid: version 4, of the IETF variant. */
        fun random(): Uuid = generateV4()

        /** A random Uuid: version 4, of the IETF variant. */
        fun generateV4(): Uuid {
            val bytes = ByteArray(SIZE_BYTES) { Random.nextInt(256).toByte() }
            bytes[6] = ((bytes[6].toInt() and 0x0f) or 0x40).toByte()
            bytes[8] = ((bytes[8].toInt() and 0x3f) or 0x80).toByte()
            return fromByteArray(bytes)
        }

        private val DASHES = intArrayOf(8, 13, 18, 23)

        private const val DIGITS = "0123456789abcdef"

        private fun isHexDigit(char: Char): Boolean = char in '0'..'9' || char in 'a'..'f' || char in 'A'..'F'

        private fun byteHex(value: Int): String = DIGITS[value shr 4].toString() + DIGITS[value and 0x0f]

        private fun wordHex(word: Int): String = byteHex((word ushr 24) and 0xff) + byteHex((word ushr 16) and 0xff) +
            byteHex((word ushr 8) and 0xff) + byteHex(word and 0xff)

        private fun hexByte(
            text: String,
            at: Int,
        ): Int = DIGITS.indexOf(text[at]) * 16 + DIGITS.indexOf(text[at + 1])

        private fun longOf(
            high: Int,
            low: Int,
        ): Long = (high.toLong() shl 32) or (low.toLong() and 0xffffffffL)
    }
}
