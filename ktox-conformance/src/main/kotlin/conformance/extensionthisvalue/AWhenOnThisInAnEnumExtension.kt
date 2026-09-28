package conformance.extensionthisvalue.awhenonthisinanenumextension

enum class Mode { A, B }

fun Mode.describe(): String {
    val k: String =
        when (this) {
            Mode.A -> "a"
            Mode.B -> "b"
        }
    return k + "!"
}

fun probe(): String = Mode.A.describe() + "," + Mode.B.describe()
