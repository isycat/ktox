package conformance.lazycaching.asinglestatementlazynullmemoizes

var runs = 0

fun compute(): Int? {
    runs += 1
    return null
}

val absent: Int? by lazy { compute() }

fun probe(): String {
    val first = absent == null
    val second = absent == null
    return "${first}/${second}/${runs}"
}
