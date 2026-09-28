package conformance.qualifiedstandardlibrary.standardlibrarycallsspelledwiththeirpackagereachthestandardl

fun probe(): String {
    val roll = kotlin.random.Random.nextInt(1, 2)
    val magnitude = kotlin.math.abs(-3)
    val larger = kotlin.math.max(2, 5)
    val count = kotlin.collections.listOf(1, 2, 3).size
    return "" + roll + "," + magnitude + "," + larger + "," + count
}
