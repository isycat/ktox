package conformance.stringsurface.comparetoordersaskotlinsdoes

fun probe(): String {
    return "" + "a".compareTo("B") + "|" + "abc".compareTo("abc") + "|" + "b".compareTo("a") + "|" + "ab".compareTo("abc")
}
