package conformance.compoundelvisorder.acompoundassignmentreadsitstargetbeforetheliftedelvis

var total = 0

fun side(): Int? {
    total += 10
    return 3
}

fun accumulate(): String {
    total = 0
    total += side() ?: return "jumped"
    return "$total"
}

fun probe(): String = accumulate()
