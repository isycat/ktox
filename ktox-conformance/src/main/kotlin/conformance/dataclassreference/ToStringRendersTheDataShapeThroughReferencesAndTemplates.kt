package conformance.dataclassreference.tostringrendersthedatashapethroughreferencesandtemplates

data class Point(val x: Int, val y: Int)
fun probe(): String {
    val p = Point(3, 4)
    return "$p"
}
