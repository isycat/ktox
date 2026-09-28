package conformance.elementequality.aclasswithnodeclaredequalitykeepsidentitythroughsetandmappat

class Handle(val a: Int)

fun probe(): String {
    val setSize = setOf(Handle(1), Handle(1)).size
    val contains = Handle(2) in setOf(Handle(2))
    val mapMiss = mapOf(Handle(1) to "x")[Handle(1)] == null
    return "$setSize/$contains/$mapMiss"
}
