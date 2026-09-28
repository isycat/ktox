package conformance.whensubjectequality.adataclasssubjectmatchesanequalvalue

data class Point(val x: Int, val y: Int)

fun probe(): String =
    when (Point(1, 2)) {
        Point(9, 9) -> "wrong"
        Point(1, 2) -> "hit"
        else -> "miss"
    }
