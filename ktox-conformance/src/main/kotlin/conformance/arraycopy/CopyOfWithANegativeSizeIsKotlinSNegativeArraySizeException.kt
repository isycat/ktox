package conformance.arraycopy.copyofwithanegativesizeiskotlinsnegativearraysizeexception

fun probe(): String =
    try {
        "" + intArrayOf(1).copyOf(-1).size
    } catch (e: NegativeArraySizeException) {
        "NegativeArraySizeException"
    } catch (e: IllegalArgumentException) {
        "IllegalArgumentException"
    }
