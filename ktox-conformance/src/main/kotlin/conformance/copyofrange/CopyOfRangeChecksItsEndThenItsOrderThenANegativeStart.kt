package conformance.copyofrange.copyofrangechecksitsendthenitsorderthenanegativestart

fun rangeFace(block: () -> Int): String =
    try {
        "" + block()
    } catch (e: ArrayIndexOutOfBoundsException) {
        "ArrayIndexOutOfBoundsException"
    } catch (e: IndexOutOfBoundsException) {
        "IndexOutOfBoundsException"
    } catch (e: IllegalArgumentException) {
        "IllegalArgumentException"
    } catch (e: Exception) {
        "Exception"
    }

fun probe(): String {
    val a = intArrayOf(1, 2, 3)
    return rangeFace { a.copyOfRange(1, 3).size } + "/" + rangeFace { a.copyOfRange(0, 9).size } + "/" +
        rangeFace { a.copyOfRange(3, 1).size } + "/" + rangeFace { a.copyOfRange(-1, 2).size } + "/" +
        rangeFace { a.copyOfRange(-1, -2).size }
}
