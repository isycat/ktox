package conformance.toplevelaccessorproperty.atoplevelgetterbodiedvalreadsthroughitsaccessor

var backing = 5

val top: Int
    get() = backing + 1

fun probe(): String {
    val a = top
    backing = 6
    return "$a/$top"
}
