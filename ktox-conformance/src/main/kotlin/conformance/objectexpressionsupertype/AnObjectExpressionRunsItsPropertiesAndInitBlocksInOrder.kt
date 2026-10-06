package conformance.objectexpressionsupertype.anobjectexpressionrunsitspropertiesandinitblocksinorder

// An object expression with nothing to inherit runs its property initializers and its init blocks in the order it
// declares them: a property after an init block reads what the block left.
fun probe(): String {
    val log = mutableListOf<String>()
    val o =
        object {
            var n = 1.also { log += "n" }

            init {
                n += 41
                log += "init"
            }

            val m = (n * 2).also { log += "m" }
        }
    return "" + o.n + " " + o.m + " " + log
}
