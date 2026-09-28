package conformance.extensionimplicitreceivermember.anextensionreadsitsbuiltinreceiversmemberswithoutnamingit

fun <T> List<T>.lastItem(): T = this[size - 1]

fun String.shout(): String = uppercase() + length

fun <K, V> Map<K, V>.sizeLabel(): String = "n=" + size + (if (isEmpty()) "!" else "")

fun probe(): String =
    listOf(1, 2, 3).lastItem().toString() + "|" + "ab".shout() + "|" + mapOf(1 to 2).sizeLabel() + "|" +
        listOf(4, 5).run { size } + "|" + with("xyz") { length }
