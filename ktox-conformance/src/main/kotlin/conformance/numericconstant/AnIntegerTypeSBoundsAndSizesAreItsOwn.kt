package conformance.numericconstant.anintegertypesboundsandsizesareitsown

fun probe(): String =
    "" + Int.MAX_VALUE + "," + Int.MIN_VALUE + "," + Int.SIZE_BITS + "," + Int.SIZE_BYTES +
        "," + Short.MAX_VALUE + "," + Short.MIN_VALUE + "," + Byte.MAX_VALUE + "," + Byte.MIN_VALUE
