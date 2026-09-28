package conformance.safeletstatement.asafeletwhoselambdaanswersnothingrunsonlyforavalue

var seen = 0

fun touch(v: Int?) {
    v?.let { seen += it }
}

fun probe(): String {
    touch(3)
    touch(null)
    touch(4)
    return "$seen"
}
