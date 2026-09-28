package conformance.nestedclassifieremission.anobjectsowninitializermayconstructitsnestedclass

object Holder {
    class Row(val v: Int)

    val first: Int = Row(9).v
}

fun probe(): String = "" + Holder.first
