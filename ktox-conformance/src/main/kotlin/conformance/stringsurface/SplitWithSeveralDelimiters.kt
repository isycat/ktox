package conformance.stringsurface.splitwithseveraldelimiters

fun probe(): String {
    return "a,b;c".split(",", ";").joinToString("|") + "/" + "a,,b".split(",").size + "/" + "x--y-z".split("--", "-").joinToString("|")
}
