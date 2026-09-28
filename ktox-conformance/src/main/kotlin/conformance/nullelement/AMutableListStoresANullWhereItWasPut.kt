package conformance.nullelement.amutableliststoresanullwhereitwasput

fun probe(): String {
    val xs = mutableListOf<String?>()
    xs.add(null)
    xs.add("z")
    return "${xs.size}|${xs.joinToString()}|${xs[0]}"
}
