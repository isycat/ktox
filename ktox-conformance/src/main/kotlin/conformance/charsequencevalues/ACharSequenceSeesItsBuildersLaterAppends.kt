package conformance.charsequencevalues.acharsequenceseesitsbuilderslaterappends

// A CharSequence that holds a StringBuilder is the builder: what is appended to the builder after it was handed over
// is read through the CharSequence too.
fun probe(): String {
    val builder = StringBuilder()
    builder.append("abc")
    val held: CharSequence = builder
    val all: List<CharSequence> = listOf("xy", builder)
    builder.append("b")
    return "" + held.length + "|" + held.last() + "|" + all.map { it.length } + "|" + held
}
