package conformance.mapspreadruntime.avarargpassthroughbuildsthecallersentries

fun make(vararg ps: Pair<String, Int>): Map<String, Int> = mapOf(*ps)

fun probe(): String = "${make("x" to 7, "y" to 8)["y"]}"
