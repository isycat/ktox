package conformance.sublistbounds.sublistreportsarangethelistdoesnotholdinsteadofansweringasli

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
    boundsFace { listOf(1, 2, 3).subList(1, 3) } + "/" +
        boundsFace { listOf(1, 2, 3).subList(0, 9) } + "/" +
        boundsFace { listOf(1, 2, 3).subList(3, 1) } + "/" +
        boundsFace { listOf(1, 2, 3).subList(-1, 2) }
