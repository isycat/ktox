package conformance.stdlibthrowtype.theparsingsizeandlookupthrowscarrythetypeskotlinthrows

data class K(
    val v: Int,
)

fun parseFace(block: () -> Unit): String =
    try {
        block()
        "no throw"
    } catch (e: NumberFormatException) {
        "NumberFormatException"
    } catch (e: NoSuchElementException) {
        "NoSuchElementException"
    } catch (e: IllegalArgumentException) {
        "IllegalArgumentException"
    } catch (e: Exception) {
        "Exception"
    }

fun probe(): String =
    parseFace { 'x'.digitToInt() } + "/" +
        parseFace { 99.digitToChar() } + "/" +
        parseFace { listOf(1, 2).chunked(0) } + "/" +
        parseFace { listOf(1, 2).windowed(0) } + "/" +
        parseFace { mapOf(K(1) to "a").getValue(K(2)) } + "/" +
        parseFace { "nope".toBooleanStrict() } + "/" +
        parseFace { "abc".toInt() }
