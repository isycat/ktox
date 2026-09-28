package conformance.enumextensionread.abareordinalinanextension

enum class Mode { A, B }

fun Mode.k(x: Int): Int = ordinal + x

fun probe(): String = "" + Mode.A.k(1) + "," + Mode.B.k(1)
