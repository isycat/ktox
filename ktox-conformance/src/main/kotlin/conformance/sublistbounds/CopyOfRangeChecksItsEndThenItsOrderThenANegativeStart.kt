package conformance.sublistbounds.copyofrangechecksitsendthenitsorderthenanegativestart

fun boundsFace(block: () -> Unit): String =
    try {
        block()
        "no throw"
    } catch (e: ArrayIndexOutOfBoundsException) {
        "ArrayIndexOutOfBoundsException"
    } catch (e: IllegalArgumentException) {
        "IllegalArgumentException"
    } catch (e: IndexOutOfBoundsException) {
        "IndexOutOfBoundsException"
    } catch (e: Exception) {
        "Exception"
    }

fun probe(): String =
    boundsFace { intArrayOf(1, 2, 3).copyOfRange(1, 3) } + "/" +
        boundsFace { intArrayOf(1, 2, 3).copyOfRange(0, 9) } + "/" +
        boundsFace { intArrayOf(1, 2, 3).copyOfRange(3, 1) } + "/" +
        boundsFace { intArrayOf(1, 2, 3).copyOfRange(-1, 2) } + "/" +
        boundsFace { intArrayOf(1, 2, 3).copyOfRange(-1, -2) }
