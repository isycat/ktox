@file:OptIn(kotlin.uuid.ExperimentalUuidApi::class)

package conformance.uuids.auuidhashesordersandconvertsasthestandardlibrary

import kotlin.uuid.Uuid

// A Uuid hashes as the standard library's (its two halves xor-ed), orders by its bits as unsigned numbers, reads and
// writes its 16 bytes and its two Longs, and refuses text that spells none with the standard library's message.
fun probe(): String {
    val a = Uuid.parse("550e8400-e29b-41d4-a716-446655440000")
    val b = Uuid.parseHex("550E8400E29B41D4A716446655440001")
    val high = Uuid.parse("ffffffff-0000-0000-0000-000000000000")
    val bytes = a.toByteArray()
    return listOf(
        a.hashCode(),
        b.hashCode(),
        high.hashCode(),
        a < b,
        b.compareTo(a),
        a < high,
        listOf(high, b, Uuid.NIL, a).sorted(),
        a.toHexString(),
        b.toHexDashString(),
        bytes.size,
        bytes[0],
        bytes[15],
        bytes.joinToString(",") { (it.toInt() and 0xff).toString(16) },
        Uuid.fromByteArray(bytes) == a,
        Uuid.fromLongs(1L, 2L),
        Uuid.fromLongs(-1L, 0L),
        Uuid.fromLongs(0L, -2L).toLongs { most, least -> "$most $least" },
        Uuid.parseOrNull("550e8400-e29b-41d4-a716-44665544000g"),
        Uuid.parseHexDashOrNull("550e8400e29b-41d4-a716-4466554400000"),
        Uuid.parseHexOrNull("550e8400e29b41d4a716446655440000"),
        runCatching { Uuid.parse("x") }.exceptionOrNull()?.message,
        runCatching { Uuid.fromByteArray(ByteArray(3)) }.exceptionOrNull()?.message,
    ).toString()
}
