package conformance.integerdivisionshapes.aforloopvariabledividesasaninteger

fun probe(): String {
    val out = mutableListOf<Int>()
    for (i in 0..4) out.add(i / 3)
    return out.joinToString(",")
}
