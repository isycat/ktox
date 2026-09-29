package conformance.toplevelaccessors.atoplevelvarwithasetteralone

var sets = 0

var total: Int = 0
    set(value) {
        field = value
        sets += 1
    }

var label = "a"
    set(value) {
        field = value + "!"
    }

fun probe(): String {
    val before = total
    total = 4
    total += 3
    total++
    label = "b"
    label += "c"
    return "" + before + "," + total + "," + sets + "," + label
}
