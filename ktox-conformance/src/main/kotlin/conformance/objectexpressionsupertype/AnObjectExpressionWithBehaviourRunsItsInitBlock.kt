package conformance.objectexpressionsupertype.anobjectexpressionwithbehaviourrunsitsinitblock

// An object expression with a function of its own runs its init block when it is made, as one with data alone does.
fun probe(): String {
    val o =
        object {
            var n = 1

            init {
                n = 42
            }

            fun get(): Int = n
        }
    return "" + o.get()
}
