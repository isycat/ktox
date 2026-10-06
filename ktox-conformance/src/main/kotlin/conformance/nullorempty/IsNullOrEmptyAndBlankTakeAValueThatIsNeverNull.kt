package conformance.nullorempty.isnulloremptyandblanktakeavaluethatisnevernull

// isNullOrEmpty and isNullOrBlank answer for a nullable receiver and for one that is never null alike: a String, a
// List, a Map, held or not, empty or not.
fun probe(): String {
    val word = "x"
    val spaces = "  "
    val maybeWord: String? = "y"
    val none: String? = null
    val items = listOf(1)
    val noItems = emptyList<Int>()
    val maybeItems: List<Int>? = null
    val table = mapOf(1 to "a")
    val maybeTable: Map<Int, String>? = emptyMap()
    return listOf(
        word.isNullOrEmpty(),
        word.isNullOrBlank(),
        spaces.isNullOrBlank(),
        spaces.isNullOrEmpty(),
        "".isNullOrEmpty(),
        maybeWord.isNullOrBlank(),
        none.isNullOrBlank(),
        none.isNullOrEmpty(),
        items.isNullOrEmpty(),
        noItems.isNullOrEmpty(),
        maybeItems.isNullOrEmpty(),
        table.isNullOrEmpty(),
        maybeTable.isNullOrEmpty(),
    ).joinToString(",")
}
