package conformance.sizedfactory.asizedfactorycanbethereceiverofacall

fun probe(): String = "" + IntArray(4).size + "," + List(2) { it }.size
