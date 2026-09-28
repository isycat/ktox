package conformance.stdlibedge.windowedchunkedassociatewithandtakelast

fun probe(): String {
    val windows = listOf(1, 2, 3, 4).windowed(2).joinToString(";") { it.joinToString(",") }
    val stepped = listOf(1, 2, 3, 4).windowed(3, 2).joinToString(";") { it.joinToString(",") }
    val chunks = listOf(1, 2, 3, 4, 5).chunked(2).joinToString(";") { it.joinToString(",") }
    val assoc = listOf("k", "kk").associateWith { it.length }.entries.joinToString(",") { it.key + "=" + it.value }
    val tail = "hello".takeLast(2) + "/" + "hi".takeLast(5) + "/" + listOf(1, 2, 3).takeLast(2).joinToString(",")
    return "${windows}|${stepped}|${chunks}|${assoc}|${tail}"
}
