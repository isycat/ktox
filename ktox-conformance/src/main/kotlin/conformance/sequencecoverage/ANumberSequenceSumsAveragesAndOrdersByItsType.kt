package conformance.sequencecoverage.anumbersequencesumsaveragesandordersbyitstype

// A sequence of each kind of number sums, averages and answers its extremes as that kind: a Byte's and a Short's sums
// are Ints, a Long's a Long, a Float's a Float; an empty one has no extreme.
fun probe(): String {
    val bytes = sequenceOf<Byte>(1, 2, 4)
    val shorts = sequenceOf<Short>(3, 6)
    val longs = sequenceOf(10L, 20L, 31L)
    val floats = sequenceOf(1.5f, 2.25f)
    val doubles = sequenceOf(0.5, 2.75)
    val noFloats = emptySequence<Float>()
    val noDoubles = emptySequence<Double>()
    return listOf(
        bytes.sum(),
        bytes.average(),
        shorts.sum(),
        shorts.average(),
        longs.sum(),
        longs.average(),
        floats.sum(),
        floats.average(),
        floats.max(),
        floats.min(),
        floats.maxOrNull(),
        floats.minOrNull(),
        doubles.average(),
        doubles.maxOrNull(),
        doubles.minOrNull(),
        noFloats.maxOrNull(),
        noDoubles.minOrNull(),
    ).joinToString(" ")
}
