package conformance.stdlibthrowtype.theemptycollectionandnegativecountthrowscarrythetypeskotlint

fun face(block: () -> Unit): String =
    try {
        block()
        "no throw"
    } catch (e: NoSuchElementException) {
        "NoSuchElementException"
    } catch (e: IllegalArgumentException) {
        "IllegalArgumentException"
    } catch (e: IndexOutOfBoundsException) {
        "IndexOutOfBoundsException"
    } catch (e: UnsupportedOperationException) {
        "UnsupportedOperationException"
    } catch (e: Exception) {
        "Exception"
    }

fun probe(): String =
    face { listOf<Int>().first() } + "/" +
        face { listOf(1, 2).first { it > 5 } } + "/" +
        face { listOf<Int>().reduce { a, b -> a + b } } + "/" +
        face { listOf<Int>().maxOf { it } } + "/" +
        face { listOf(1).take(-1) }
