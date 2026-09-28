package conformance.enumextensionread.anexplicitthisreadinanextension

enum class Tier(val weight: Int) {
    LOW(1),
    HIGH(5),
}

fun Tier.explicit(): Int = this.weight + this.ordinal

fun probe(): String = "" + Tier.LOW.explicit() + "," + Tier.HIGH.explicit()
