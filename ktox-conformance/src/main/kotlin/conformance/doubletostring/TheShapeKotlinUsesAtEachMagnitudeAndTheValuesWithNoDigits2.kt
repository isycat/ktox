package conformance.doubletostring.theshapekotlinusesateachmagnitudeandthevalueswithnodigits2

fun probe(): String =
    "" + 0.0 + "," + 0.001 + "," + 0.0001 + "," + 1.5e-7 + "," + 9999999.0 +
        "," + 1.0e7 + "," + 1.0e20 + "," + 0.1 + "," + (1.0 / 3) +
        "|" + (0.0 / 0.0) + "," + (1.0 / 0.0) + "," + (-1.0 / 0.0)
