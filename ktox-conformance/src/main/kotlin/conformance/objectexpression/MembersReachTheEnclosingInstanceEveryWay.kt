package conformance.objectexpression.membersreachtheenclosinginstanceeveryway

interface Ticker {
    fun tick(): Int
}

class Holder(val step: Int) {
    var count = 0
    val label: String
        get() = "h" + count

    fun bump(by: Int): Int {
        count += by
        return count
    }

    fun listener(): Ticker =
        object : Ticker {
            var own = 100
            val started = count + step

            override fun tick(): Int {
                count = count + step
                count += 1
                count++
                own += bump(1)
                return own + this@Holder.count + label.length + started
            }
        }

    fun nested(): Ticker =
        object : Ticker {
            override fun tick(): Int {
                val inner =
                    object : Ticker {
                        override fun tick(): Int {
                            count += 10
                            return count + step
                        }
                    }
                return inner.tick() + count
            }
        }
}

fun probe(): String {
    val holder = Holder(2)
    val ticker = holder.listener()
    val first = ticker.tick()
    val second = ticker.tick()
    val third = holder.nested().tick()
    return "" + first + "," + second + "," + third + "," + holder.count + "," + holder.label
}
