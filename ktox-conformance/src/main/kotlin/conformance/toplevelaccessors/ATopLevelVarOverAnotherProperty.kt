package conformance.toplevelaccessors.atoplevelvaroveranotherproperty

var log = ""

private var stored: Int = 5

var total: Int
    get() {
        log += "g"
        return stored + 1
    }
    set(value) {
        log += "s"
        stored = value * 2
    }

val doubled: Int
    get() = stored * 2

fun probe(): String {
    val first = total
    total = 10
    total += 1
    total++
    return "" + first + "," + total + "," + doubled + "," + log
}
