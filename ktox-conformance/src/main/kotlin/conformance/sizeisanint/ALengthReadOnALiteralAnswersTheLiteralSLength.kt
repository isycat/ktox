package conformance.sizeisanint.alengthreadonaliteralanswerstheliteralslength

fun probe(): String = "" + "abc".length + "," + "".length + "," + "abc".isEmpty() + "," + "".isEmpty()
