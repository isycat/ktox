package conformance.propertyreferences.abarepropertyreferencereadsthroughitsreceiver

var made = 4

fun read(f: () -> Int): Int = f()

class Box(val n: Int) {
    var m = 2

    fun twice(x: Int): Int = x * 2

    fun viaBare(): String {
        val n0 = ::n
        val m0 = ::m
        m = 6
        return "" + n0() + read(::n) + m0() + listOf(1, 2).map(::twice)
    }
}

fun probe(): String {
    val top = ::made
    made = 8
    return "" + top() + "," + read(::made) + "," + Box(3).viaBare()
}
