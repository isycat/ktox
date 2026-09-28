package conformance.stringsplitedge.splittakesignorecase

fun probe(): String {
    val abc = "abc"
    val empty = ""
    val commas = "a,b,,c"
    val digits = "a1b2c"
    val framed = ",a,"
    val ab = "ab"
    val nothing = ""
    val negative =
        try {
            abc.split(",", limit = -1)
            "no"
        } catch (e: IllegalArgumentException) {
            "threw"
        }
    return listOf(
        abc.split("").joinToString("/"),
        abc.split("", limit = 2).joinToString("/"),
        abc.split("b", "").joinToString("/"),
        abc.split("", "b").joinToString("/"),
        empty.split("").joinToString("/"),
        commas.split(",").joinToString("/"),
        commas.split(",", limit = 2).joinToString("/"),
        commas.split(",", limit = 1).joinToString("/"),
        digits.split("1", "2", limit = 2).joinToString("/"),
        "a.b".split('.').joinToString("/"),
        "a.b-c".split('.', '-').joinToString("/"),
        framed.split(",").joinToString("/"),
        empty.split(",").joinToString("/"),
        ab.split(nothing).joinToString("/"),
        negative,
    ).joinToString("|")
}
