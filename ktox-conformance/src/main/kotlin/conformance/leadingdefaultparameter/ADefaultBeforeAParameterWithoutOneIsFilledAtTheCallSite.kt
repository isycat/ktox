package conformance.leadingdefaultparameter.adefaultbeforeaparameterwithoutoneisfilledatthecallsite

fun label(prefix: String = "#", n: Int): String = "$prefix$n"

fun calls(extra: String = "none", block: () -> Int): String = "$extra:${block()}"

fun probe(): String {
    val named = label(n = 3)
    val positional = label("@", 4)
    val lambdaOnly = calls { 1 }
    val both = calls("x") { 2 }
    return "$named|$positional|$lambdaOnly|$both"
}
