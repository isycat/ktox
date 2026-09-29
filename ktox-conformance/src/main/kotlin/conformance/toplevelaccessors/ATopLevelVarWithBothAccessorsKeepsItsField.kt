package conformance.toplevelaccessors.atoplevelvarwithbothaccessorskeepsitsfield

var log = ""

var total: Int = 5
    get() {
        log += "g"
        return field + 1
    }
    set(value) {
        log += "s"
        field = value * 2
    }

fun probe(): String {
    val first = total
    total = 10
    total += 1
    return "" + first + "," + total + "," + log
}
