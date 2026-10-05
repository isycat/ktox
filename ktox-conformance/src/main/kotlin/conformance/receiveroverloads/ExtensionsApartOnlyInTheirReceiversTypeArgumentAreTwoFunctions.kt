package conformance.receiveroverloads.extensionsapartonlyintheirreceiverstypeargumentaretwofunctions

// Extensions of one name on one receiver class are different functions when what the receiver holds differs - one
// answers for a list of ints, another for a list of strings, another for a list of lists - each called by its receiver.
// The standard library's sequences have such sets of their own (sum, average, max, flatten).
@JvmName("describeInts")
fun List<Int>.describe(): String = "ints:${sum()}"

@JvmName("describeStrings")
fun List<String>.describe(): String = "strings:${joinToString("")}"

@JvmName("describeLists")
fun List<List<Int>>.describe(): String = "lists:$size"

fun probe(): String =
    listOf(
        listOf(1, 2).describe(),
        listOf("a", "b").describe(),
        listOf(listOf(1), listOf(2)).describe(),
        sequenceOf(1, 2, 3).sum(),
        sequenceOf(1.5, 2.0).sum(),
        sequenceOf(2, 5).average(),
        sequenceOf(3L, 4L).sum(),
        listOf(sequenceOf(1), sequenceOf(2, 3)).asSequence().flatten().toList(),
        listOf(listOf(4), listOf(5)).asSequence().flatten().toList(),
        sequenceOf(2.5, 1.5).max(),
        sequenceOf("b", "a").max(),
        sequenceOf(2.5, 1.5).min(),
        sequenceOf("b", "a").minOrNull(),
    ).joinToString(" ")
