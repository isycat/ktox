package conformance.extensionthisvalue.anifonthisinanenumextension

enum class Mode { A, B }

fun Mode.flag(): String {
    val f = if (this == Mode.A) "first" else "second"
    return f
}

fun probe(): String = Mode.A.flag() + "," + Mode.B.flag()
