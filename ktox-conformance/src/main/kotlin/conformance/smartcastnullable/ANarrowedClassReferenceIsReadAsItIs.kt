package conformance.smartcastnullable.anarrowedclassreferenceisreadasitis

class Box(val v: Int)

fun read(b: Box?): Int = if (b != null) b.v else -1

fun probe(): String = "" + read(null) + "|" + read(Box(3))
