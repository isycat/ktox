package conformance.toplevelaccessors.atoplevelpropertystepsthroughitsaccessors

var log = ""

private var stored: Int = 2147483646

var total: Int
    get() {
        log += "g"
        return stored
    }
    set(value) {
        log += "s"
        stored = value
    }

fun probe(): String {
    total++
    val after = total++
    val before = ++total
    total -= 1
    --total
    val last = total--
    return "" + after + "," + before + "," + last + "," + total + "," + log
}
