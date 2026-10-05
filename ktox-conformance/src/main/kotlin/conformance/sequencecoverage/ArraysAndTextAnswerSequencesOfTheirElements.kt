package conformance.sequencecoverage.arraysandtextanswersequencesoftheirelements

// Every array type answers the sequence of its elements, and text answers the sequences of its pieces: chunks, windows
// with and without partial ones and a transform, the parts a regex, a set of characters or a spread array of
// delimiters splits it into, and its lines.
fun probe(): String =
    listOf(
        intArrayOf(1, 2).asSequence().toList(),
        longArrayOf(3L).asSequence().toList(),
        shortArrayOf(4).asSequence().toList(),
        byteArrayOf(5).asSequence().toList(),
        doubleArrayOf(6.5).asSequence().toList(),
        floatArrayOf(7.5f).asSequence().toList(),
        booleanArrayOf(true, false).asSequence().toList(),
        charArrayOf('x', 'y').asSequence().toList(),
        intArrayOf().asSequence().count(),
        "abcde".chunkedSequence(2).toList(),
        "abcde".chunkedSequence(2) { it.length }.toList(),
        "abcde".windowedSequence(3).toList(),
        "abcde".windowedSequence(3, 2, partialWindows = true).toList(),
        "abcde".windowedSequence(2, 3) { it.toString().uppercase() }.toList(),
        "a1b22c".splitToSequence(Regex("[0-9]+")).toList(),
        "a1b22c".splitToSequence(Regex("[0-9]+"), limit = 2).toList(),
        "a-b_c".splitToSequence('-', '_').toList(),
        "aXbxc".splitToSequence('x', ignoreCase = true).toList(),
        "one\ntwo\r\nthree".lineSequence().toList(),
        "a,b;c".splitToSequence(*arrayOf(",", ";")).toList(),
        "x\ny\n".lineSequence().count(),
    ).joinToString("|")
