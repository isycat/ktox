@file:OptIn(kotlin.uuid.ExperimentalUuidApi::class)

package conformance.uuids.auuidreadsandwritesitstext

import kotlin.uuid.Uuid

// A Uuid parses its text in either case and prints it back in lower case; parseOrNull answers null for text that is
// none; a random one is a version 4 Uuid of the standard form, and two of them differ.
fun probe(): String {
    val text = "550e8400-e29b-41d4-a716-446655440000"
    val parsed = Uuid.parse(text)
    val upper = Uuid.parse(text.uppercase())
    val random = Uuid.random()
    val randomText = random.toString()
    return listOf(
        parsed.toString(),
        parsed == upper,
        parsed.toString() == text,
        Uuid.parseOrNull("not a uuid"),
        Uuid.parseOrNull(text) == parsed,
        randomText.length,
        randomText[14],
        randomText[19] in "89ab",
        randomText.count { it == '-' },
        random == Uuid.random(),
        parsed.hashCode() == upper.hashCode(),
        Uuid.NIL.toString(),
    ).toString()
}
