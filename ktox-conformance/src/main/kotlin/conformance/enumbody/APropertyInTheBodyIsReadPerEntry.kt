package conformance.enumbody.apropertyinthebodyisreadperentry

enum class Tier(val base: Int) {
    ONE(1),
    TWO(2),
    ;

    val doubled = base * 2

    val label: String get() = name.lowercase() + doubled

    val next: Int
        get() {
            val step = ordinal + 1
            return base + step
        }
}

fun probe(): String = Tier.entries.joinToString(",") { it.label + ":" + it.doubled + ":" + it.next }
