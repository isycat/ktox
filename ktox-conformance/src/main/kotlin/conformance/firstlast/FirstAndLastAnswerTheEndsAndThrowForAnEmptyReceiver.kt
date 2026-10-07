package conformance.firstlast.firstandlastanswertheendsandthrowforanemptyreceiver

// first() and last() without a predicate answer the ends of a list, a string, a set, a range and a sequence, and throw
// NoSuchElementException for an empty one: Kotlin's message for an empty list, and the throw itself for the others.
private fun ofList(): String =
    try {
        val items = listOf(3, 1, 2)
        "${items.first()} ${items.last()}"
    } catch (e: NoSuchElementException) {
        "threw"
    }

private fun ofString(): String =
    try {
        val text = "ktox"
        "${text.first()} ${text.last()}"
    } catch (e: NoSuchElementException) {
        "threw"
    }

private fun ofSet(): String =
    try {
        val names = setOf("a", "b", "c")
        "${names.first()} ${names.last()}"
    } catch (e: NoSuchElementException) {
        "threw"
    }

private fun ofRange(): String =
    try {
        val stepped = 1..10 step 4
        "${(1..3).first()} ${(1..3).last()} ${stepped.first()} ${stepped.last()}"
    } catch (e: NoSuchElementException) {
        "threw"
    }

private fun ofChars(): String =
    try {
        val letters = 'a'..'g' step 3
        "${letters.first()} ${letters.last()}"
    } catch (e: NoSuchElementException) {
        "threw"
    }

private fun ofSequence(): String =
    try {
        "${sequenceOf(5, 6, 7).first()} ${sequenceOf(5, 6, 7).last()}"
    } catch (e: NoSuchElementException) {
        "threw"
    }

private fun ofArray(): String =
    try {
        val pair = arrayOf("x", "y")
        "${pair.first()} ${pair.last()}"
    } catch (e: NoSuchElementException) {
        "threw"
    }

private fun emptyListFirst(): String =
    try {
        listOf<Int>().first().toString()
    } catch (e: NoSuchElementException) {
        e.message ?: "no message"
    }

private fun emptyListLast(): String =
    try {
        listOf<Int>().last().toString()
    } catch (e: NoSuchElementException) {
        e.message ?: "no message"
    }

private fun emptyStringFirst(): String =
    try {
        "".first().toString()
    } catch (e: NoSuchElementException) {
        "threw"
    }

private fun emptyStringLast(): String =
    try {
        "".last().toString()
    } catch (e: NoSuchElementException) {
        "threw"
    }

private fun emptySetFirst(): String =
    try {
        setOf<Int>().first().toString()
    } catch (e: NoSuchElementException) {
        "threw"
    }

private fun emptyRangeLast(): String =
    try {
        (1..0).last().toString()
    } catch (e: NoSuchElementException) {
        "threw"
    }

private fun emptySequenceFirst(): String =
    try {
        emptySequence<Int>().first().toString()
    } catch (e: NoSuchElementException) {
        "threw"
    }

fun probe(): String =
    listOf(
        ofList(), ofString(), ofSet(), ofRange(), ofChars(), ofSequence(), ofArray(),
        emptyListFirst(), emptyListLast(), emptyStringFirst(), emptyStringLast(),
        emptySetFirst(), emptyRangeLast(), emptySequenceFirst(),
    ).joinToString("\n")
