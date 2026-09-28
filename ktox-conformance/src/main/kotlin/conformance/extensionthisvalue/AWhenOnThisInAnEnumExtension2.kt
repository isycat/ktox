package conformance.extensionthisvalue.awhenonthisinanenumextension2

enum class Mode { A, B }

fun Mode.describe(): String {
    val k =
        when (this) {
            Mode.A -> "a"
            Mode.B -> "b"
        }
    return k + "!"
}

fun probe(): String = Mode.A.describe() + "," + Mode.B.describe()
