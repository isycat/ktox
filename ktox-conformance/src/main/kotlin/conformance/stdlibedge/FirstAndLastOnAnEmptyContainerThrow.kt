package conformance.stdlibedge.firstandlastonanemptycontainerthrow

fun probe(): String {
    val first = try { listOf<Int>().first().toString() } catch (e: NoSuchElementException) { "nsee" }
    val last = try { listOf<Int>().last().toString() } catch (e: NoSuchElementException) { "nsee" }
    val firstEntry = try { mapOf<String, Int>().entries.first().key } catch (e: NoSuchElementException) { "nsee" }
    val ok = listOf(1, 2).first() + listOf(1, 2).last()
    return "${first}|${last}|${firstEntry}|${ok}"
}
