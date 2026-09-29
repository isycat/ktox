package conformance.enumbody.acompanionpropertyiscomputed

enum class Step {
    ONE,
    TWO,
    THREE,
    ;

    companion object {
        val first: Step get() = entries.first()

        val count: Int get() = entries.size

        var chosen: Step = TWO
    }
}

fun probe(): String {
    val before = Step.chosen
    Step.chosen = Step.THREE
    return "" + before + Step.first + Step.count + Step.chosen
}
