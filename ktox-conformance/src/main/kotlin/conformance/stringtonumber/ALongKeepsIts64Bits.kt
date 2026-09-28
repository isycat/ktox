package conformance.stringtonumber.alongkeepsits64bits

fun probe(): String = "" + "9007199254740993".toLong() + "," + "-9007199254740993".toLong() +
    "," + "nope".toLongOrNull()
