package conformance.extensionoverloads.twooverloadsapartonlyinwhattheirlambdaanswersaretwofunctions

// Two extension overloads whose only difference is what their function parameter answers - an Iterable or a
// Sequence - are two functions, each called where Kotlin binds it.
@OptIn(kotlin.experimental.ExperimentalTypeInference::class)
@OverloadResolutionByLambdaReturnType
fun <T> List<T>.spread(transform: (T) -> Iterable<String>): String = "list:" + flatMap(transform).joinToString(",")

@JvmName("spreadSequence")
fun <T> List<T>.spread(transform: (T) -> Sequence<String>): String =
    "sequence:" + flatMap { transform(it).toList() }.joinToString(",")

fun probe(): String =
    listOf(
        listOf(1, 2).spread { listOf("a$it") },
        listOf(1, 2).spread { sequenceOf("b$it", "c$it") },
    ).joinToString("|")
