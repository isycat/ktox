package conformance.arraysize.anegativesizeistheexceptionkotlinthrowsforthatcall

fun sizeFace(block: () -> Int): String =
    try {
        "" + block()
    } catch (e: NegativeArraySizeException) {
        "NegativeArraySizeException"
    } catch (e: IllegalArgumentException) {
        "IllegalArgumentException"
    } catch (e: Exception) {
        "Exception"
    }

fun probe(): String =
    sizeFace { intArrayOf(1).copyOf(-1).size } + "/" + sizeFace { IntArray(-1).size } + "/" +
        sizeFace { IntArray(-1) { it }.size } + "/" + sizeFace { Array(-1) { "" }.size } + "/" +
        sizeFace { arrayOfNulls<String>(-1).size } + "/" + sizeFace { List(-1) { it }.size } + "/" +
        sizeFace { MutableList(-1) { it }.size }
