package conformance.enumextensionread.abarenameinanextension

enum class Mode { A, B }

fun Mode.label(): String = name.lowercase() + "!"

fun probe(): String = Mode.A.label() + "," + Mode.B.label()
