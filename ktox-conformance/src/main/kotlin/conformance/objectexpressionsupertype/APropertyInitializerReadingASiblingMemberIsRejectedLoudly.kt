package conformance.objectexpressionsupertype.apropertyinitializerreadingasiblingmemberisrejectedloudly

fun probe(): String {
    val o = object { val a = 1; val b = a + 1 }
    return "" + o.b
}
