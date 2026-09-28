package conformance.elementequality.aclasswithnodeclaredequalitykeepsidentityaskotlindoes

class Handle(val a: Int)

fun probe(): String = listOf(Handle(1)).contains(Handle(1)).toString()
