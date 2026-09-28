package conformance.stringification.templatepartswithsideeffectsevaluatelefttoright

var order = ""

fun step(label: String, value: Int): Int {
    order += label
    return value
}

fun probe(): String {
    val text = "a=${step("A", 1)} b=${step("B", 2)} c=${step("C", 3)}"
    return text + "|" + order
}
