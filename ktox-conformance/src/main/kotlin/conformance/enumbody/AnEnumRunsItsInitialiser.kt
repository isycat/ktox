package conformance.enumbody.anenumrunsitsinitialiser

enum class Code(raw: String, val weight: Int = 1) {
    ALPHA("a"),
    BETA("b", 5),
    GAMMA(weight = 7, raw = "g"),
    DELTA(9),
    ;

    val text: String

    init {
        text = raw + raw + weight
    }

    constructor(number: Int) : this("n" + number, number)
}

fun probe(): String = Code.entries.joinToString(",") { it.text + it.weight }
