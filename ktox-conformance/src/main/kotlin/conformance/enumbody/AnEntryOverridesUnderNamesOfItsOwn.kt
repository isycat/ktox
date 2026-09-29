package conformance.enumbody.anentryoverridesundernamesofitsown

interface Priced {
    fun price(amount: Int, rate: Int): Int = amount * rate

    fun tag(): String
}

enum class Tariff(val base: Int) : Priced {
    FLAT(10) {
        override fun price(units: Int, factor: Int): Int = base + units

        override fun tag(): String = "flat" + this.base + helper()

        override fun discount(percent: Int): Int = percent / 2

        private fun helper(): String = "!" + name.length + ordinal
    },
    SCALED(20) {
        override fun tag(): String = "scaled" + base + this.ordinal
    },
    FREE(0) {
        override fun price(a: Int, b: Int): Int = 0

        override fun tag(): String = name.lowercase()
    },
    ;

    open fun discount(amount: Int): Int = amount + base
}

fun quote(priced: Priced): String = priced.tag() + "=" + priced.price(3, 4)

fun probe(): String =
    Tariff.entries.joinToString(",") { quote(it) + "/" + it.price(1, 2) + "/" + it.discount(10) }
