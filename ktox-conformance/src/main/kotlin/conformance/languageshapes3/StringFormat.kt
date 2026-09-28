package conformance.languageshapes3.stringformat

fun probe(): String =
    "%d-%s".format(3, "x") + "|" + String.format("%.2f", 3.14159) + "|" + "%05d".format(42) + "|" + "%s|%3d|%-3d|".format("a", 7, 7) + "|" + "%x %X %c %%".format(255, 255, 'q') + "|" + "%08.3f".format(-2.5)
