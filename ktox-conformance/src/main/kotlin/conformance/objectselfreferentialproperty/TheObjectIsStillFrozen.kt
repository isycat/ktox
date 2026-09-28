package conformance.objectselfreferentialproperty.theobjectisstillfrozen

object Table {
    val rows: List<Int> = listOf(1, 2, 3)
    val rowCount: Int = rows.size
}

fun probe(): String = "${Table.rowCount}"
