package conformance.objectexpressionsupertype.amemberbodycapturinganenclosingmemberisrejectedloudly

interface Ticker { fun tick() }

class Holder {
    var count = 0

    fun listener(): Ticker =
        object : Ticker {
            override fun tick() {
                count = count + 1
            }
        }
}

fun probe(): String {
    val holder = Holder()
    val ticker = holder.listener()
    ticker.tick()
    ticker.tick()
    return holder.count.toString()
}
