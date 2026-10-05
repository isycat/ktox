@file:OptIn(kotlin.experimental.ExperimentalTypeInference::class)
@file:Suppress("unused", "NOTHING_TO_INLINE", "UNCHECKED_CAST", "CONFLICTING_OVERLOADS", "INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")

package com.isycat.ktox.runtime

import kotlin.random.Random

// Kotlin's sequences, as the standard library writes them, for every target ktox transpiles to. A program never names
// this package: ktox binds the program's own `kotlin.sequences` calls here, invisibly, and every target renders these
// declarations as it renders a program's own. Each answers what the standard library's of the same signature answers;
// where the standard library builds a sequence with a coroutine (`sequence { }`), an iterator class does the same, as
// lazily.
//
// Every function a program can call on a sequence, or to make one, is declared here: one left to the standard library
// would hand the runtime's objects to a target's native code, which knows nothing of them.

// ---------------------------------------------------------------------------------------------------------------------
// Making sequences
// ---------------------------------------------------------------------------------------------------------------------

fun <T> Sequence(iterator: () -> Iterator<T>): Sequence<T> = KtoxIteratorFactorySequence(iterator)

fun <T> Iterator<T>.asSequence(): Sequence<T> = KtoxIteratorFactorySequence { this }.constrainOnce()

fun <T> Iterable<T>.asSequence(): Sequence<T> = KtoxIteratorFactorySequence { this.iterator() }

fun <T> Array<out T>.asSequence(): Sequence<T> = if (isEmpty()) emptySequence() else KtoxIteratorFactorySequence { this.iterator() }

fun ByteArray.asSequence(): Sequence<Byte> = if (isEmpty()) emptySequence() else KtoxIteratorFactorySequence { this.iterator() }

fun ShortArray.asSequence(): Sequence<Short> = if (isEmpty()) emptySequence() else KtoxIteratorFactorySequence { this.iterator() }

fun IntArray.asSequence(): Sequence<Int> = if (isEmpty()) emptySequence() else KtoxIteratorFactorySequence { this.iterator() }

fun LongArray.asSequence(): Sequence<Long> = if (isEmpty()) emptySequence() else KtoxIteratorFactorySequence { this.iterator() }

fun FloatArray.asSequence(): Sequence<Float> = if (isEmpty()) emptySequence() else KtoxIteratorFactorySequence { this.iterator() }

fun DoubleArray.asSequence(): Sequence<Double> = if (isEmpty()) emptySequence() else KtoxIteratorFactorySequence { this.iterator() }

fun BooleanArray.asSequence(): Sequence<Boolean> = if (isEmpty()) emptySequence() else KtoxIteratorFactorySequence { this.iterator() }

fun CharArray.asSequence(): Sequence<Char> = if (isEmpty()) emptySequence() else KtoxIteratorFactorySequence { this.iterator() }

fun <K, V> Map<out K, V>.asSequence(): Sequence<Map.Entry<K, V>> = entries.asSequence()

fun CharSequence.asSequence(): Sequence<Char> =
    if (this is String && isEmpty()) emptySequence() else KtoxIteratorFactorySequence { this.iterator() }

fun <T> sequenceOf(vararg elements: T): Sequence<T> = elements.asSequence()

fun <T> emptySequence(): Sequence<T> = KtoxEmptySequence()

fun <T> Sequence<T>?.orEmpty(): Sequence<T> = this ?: emptySequence()

fun <T> Sequence<T>.ifEmpty(defaultValue: () -> Sequence<T>): Sequence<T> = KtoxIfEmptySequence(this, defaultValue)

fun <T> Sequence<Sequence<T>>.flatten(): Sequence<T> = KtoxFlatteningSequence(this, { it }, { it.iterator() })

@JvmName("flattenSequenceOfIterable")
fun <T> Sequence<Iterable<T>>.flatten(): Sequence<T> = KtoxFlatteningSequence(this, { it }, { it.iterator() })

fun <T, R> Sequence<Pair<T, R>>.unzip(): Pair<List<T>, List<R>> {
    val listT = ArrayList<T>()
    val listR = ArrayList<R>()
    for (pair in this) {
        listT.add(pair.first)
        listR.add(pair.second)
    }
    return Pair(listT, listR)
}

fun <T> Sequence<T>.shuffled(): Sequence<T> = shuffled(Random)

fun <T> Sequence<T>.shuffled(random: Random): Sequence<T> = KtoxShuffledSequence(this, random)

fun <T> Sequence<T>.constrainOnce(): Sequence<T> = if (this is KtoxConstrainedOnceSequence<T>) this else KtoxConstrainedOnceSequence(this)

fun <T : Any> generateSequence(nextFunction: () -> T?): Sequence<T> =
    KtoxGeneratorSequence(nextFunction) { nextFunction() }.constrainOnce()

// The standard library's own resolution rule for a lambda as the first argument: the seed FUNCTION, not a seed that
// is a function. Without it the two overloads apply alike and the call binds to neither.
@kotlin.internal.LowPriorityInOverloadResolution
fun <T : Any> generateSequence(
    seed: T?,
    nextFunction: (T) -> T?,
): Sequence<T> = if (seed == null) emptySequence() else KtoxGeneratorSequence({ seed }, nextFunction)

fun <T : Any> generateSequence(
    seedFunction: () -> T?,
    nextFunction: (T) -> T?,
): Sequence<T> = KtoxGeneratorSequence(seedFunction, nextFunction)

// ---------------------------------------------------------------------------------------------------------------------
// Elements
// ---------------------------------------------------------------------------------------------------------------------

operator fun <T> Sequence<T>.contains(element: T): Boolean = indexOf(element) >= 0

fun <T> Sequence<T>.elementAt(index: Int): T =
    elementAtOrElse(index) { throw IndexOutOfBoundsException("Sequence doesn't contain element at index $index.") }

fun <T> Sequence<T>.elementAtOrElse(
    index: Int,
    defaultValue: (Int) -> T,
): T {
    if (index < 0) return defaultValue(index)
    val iterator = iterator()
    var count = 0
    while (iterator.hasNext()) {
        val element = iterator.next()
        if (index == count++) return element
    }
    return defaultValue(index)
}

fun <T> Sequence<T>.elementAtOrNull(index: Int): T? {
    if (index < 0) return null
    val iterator = iterator()
    var count = 0
    while (iterator.hasNext()) {
        val element = iterator.next()
        if (index == count++) return element
    }
    return null
}

inline fun <T> Sequence<T>.find(predicate: (T) -> Boolean): T? = firstOrNull(predicate)

inline fun <T> Sequence<T>.findLast(predicate: (T) -> Boolean): T? = lastOrNull(predicate)

fun <T> Sequence<T>.first(): T {
    val iterator = iterator()
    if (!iterator.hasNext()) throw NoSuchElementException("Sequence is empty.")
    return iterator.next()
}

inline fun <T> Sequence<T>.first(predicate: (T) -> Boolean): T {
    for (element in this) if (predicate(element)) return element
    throw NoSuchElementException("Sequence contains no element matching the predicate.")
}

inline fun <T, R : Any> Sequence<T>.firstNotNullOf(transform: (T) -> R?): R =
    firstNotNullOfOrNull(transform) ?: throw NoSuchElementException("No element of the sequence was transformed to a non-null value.")

inline fun <T, R : Any> Sequence<T>.firstNotNullOfOrNull(transform: (T) -> R?): R? {
    for (element in this) {
        val result = transform(element)
        if (result != null) return result
    }
    return null
}

fun <T> Sequence<T>.firstOrNull(): T? {
    val iterator = iterator()
    if (!iterator.hasNext()) return null
    return iterator.next()
}

inline fun <T> Sequence<T>.firstOrNull(predicate: (T) -> Boolean): T? {
    for (element in this) if (predicate(element)) return element
    return null
}

fun <T> Sequence<T>.indexOf(element: T): Int {
    var index = 0
    for (item in this) {
        if (element == item) return index
        index++
    }
    return -1
}

inline fun <T> Sequence<T>.indexOfFirst(predicate: (T) -> Boolean): Int {
    var index = 0
    for (item in this) {
        if (predicate(item)) return index
        index++
    }
    return -1
}

inline fun <T> Sequence<T>.indexOfLast(predicate: (T) -> Boolean): Int {
    var lastIndex = -1
    var index = 0
    for (item in this) {
        if (predicate(item)) lastIndex = index
        index++
    }
    return lastIndex
}

fun <T> Sequence<T>.last(): T {
    val iterator = iterator()
    if (!iterator.hasNext()) throw NoSuchElementException("Sequence is empty.")
    var last = iterator.next()
    while (iterator.hasNext()) last = iterator.next()
    return last
}

inline fun <T> Sequence<T>.last(predicate: (T) -> Boolean): T {
    var last: T? = null
    var found = false
    for (element in this) {
        if (predicate(element)) {
            last = element
            found = true
        }
    }
    if (!found) throw NoSuchElementException("Sequence contains no element matching the predicate.")
    return last as T
}

fun <T> Sequence<T>.lastIndexOf(element: T): Int {
    var lastIndex = -1
    var index = 0
    for (item in this) {
        if (element == item) lastIndex = index
        index++
    }
    return lastIndex
}

fun <T> Sequence<T>.lastOrNull(): T? {
    val iterator = iterator()
    if (!iterator.hasNext()) return null
    var last = iterator.next()
    while (iterator.hasNext()) last = iterator.next()
    return last
}

inline fun <T> Sequence<T>.lastOrNull(predicate: (T) -> Boolean): T? {
    var last: T? = null
    for (element in this) {
        if (predicate(element)) last = element
    }
    return last
}

fun <T> Sequence<T>.single(): T {
    val iterator = iterator()
    if (!iterator.hasNext()) throw NoSuchElementException("Sequence is empty.")
    val single = iterator.next()
    if (iterator.hasNext()) throw IllegalArgumentException("Sequence has more than one element.")
    return single
}

inline fun <T> Sequence<T>.single(predicate: (T) -> Boolean): T {
    var single: T? = null
    var found = false
    for (element in this) {
        if (predicate(element)) {
            if (found) throw IllegalArgumentException("Sequence contains more than one matching element.")
            single = element
            found = true
        }
    }
    if (!found) throw NoSuchElementException("Sequence contains no element matching the predicate.")
    return single as T
}

fun <T> Sequence<T>.singleOrNull(): T? {
    val iterator = iterator()
    if (!iterator.hasNext()) return null
    val single = iterator.next()
    if (iterator.hasNext()) return null
    return single
}

inline fun <T> Sequence<T>.singleOrNull(predicate: (T) -> Boolean): T? {
    var single: T? = null
    var found = false
    for (element in this) {
        if (predicate(element)) {
            if (found) return null
            single = element
            found = true
        }
    }
    if (!found) return null
    return single
}

// ---------------------------------------------------------------------------------------------------------------------
// Filtering and slicing
// ---------------------------------------------------------------------------------------------------------------------

fun <T> Sequence<T>.drop(n: Int): Sequence<T> {
    require(n >= 0) { "Requested element count $n is less than zero." }
    return if (n == 0) this else KtoxDropSequence(this, n)
}

fun <T> Sequence<T>.dropWhile(predicate: (T) -> Boolean): Sequence<T> = KtoxDropWhileSequence(this, predicate)

fun <T> Sequence<T>.filter(predicate: (T) -> Boolean): Sequence<T> = KtoxFilteringSequence(this, true, predicate)

fun <T> Sequence<T>.filterIndexed(predicate: (index: Int, T) -> Boolean): Sequence<T> =
    KtoxTransformingSequence(KtoxFilteringSequence(KtoxIndexingSequence(this), true) { predicate(it.index, it.value) }) { it.value }

inline fun <T, C : MutableCollection<in T>> Sequence<T>.filterIndexedTo(
    destination: C,
    predicate: (index: Int, T) -> Boolean,
): C {
    var index = 0
    for (element in this) {
        if (predicate(index++, element)) destination.add(element)
    }
    return destination
}

inline fun <reified R> Sequence<*>.filterIsInstance(): Sequence<R> = filter { it is R } as Sequence<R>

inline fun <reified R, C : MutableCollection<in R>> Sequence<*>.filterIsInstanceTo(destination: C): C {
    for (element in this) if (element is R) destination.add(element)
    return destination
}

fun <T> Sequence<T>.filterNot(predicate: (T) -> Boolean): Sequence<T> = KtoxFilteringSequence(this, false, predicate)

fun <T : Any> Sequence<T?>.filterNotNull(): Sequence<T> = filterNot { it == null } as Sequence<T>

fun <C : MutableCollection<in T>, T : Any> Sequence<T?>.filterNotNullTo(destination: C): C {
    for (element in this) if (element != null) destination.add(element)
    return destination
}

inline fun <T, C : MutableCollection<in T>> Sequence<T>.filterNotTo(
    destination: C,
    predicate: (T) -> Boolean,
): C {
    for (element in this) if (!predicate(element)) destination.add(element)
    return destination
}

inline fun <T, C : MutableCollection<in T>> Sequence<T>.filterTo(
    destination: C,
    predicate: (T) -> Boolean,
): C {
    for (element in this) if (predicate(element)) destination.add(element)
    return destination
}

fun <T> Sequence<T>.take(n: Int): Sequence<T> {
    require(n >= 0) { "Requested element count $n is less than zero." }
    return if (n == 0) emptySequence() else KtoxTakeSequence(this, n)
}

fun <T> Sequence<T>.takeWhile(predicate: (T) -> Boolean): Sequence<T> = KtoxTakeWhileSequence(this, predicate)

// ---------------------------------------------------------------------------------------------------------------------
// Ordering
// ---------------------------------------------------------------------------------------------------------------------

fun <T : Comparable<T>> Sequence<T>.sorted(): Sequence<T> = KtoxSortedSequence(this, naturalOrder())

inline fun <T, R : Comparable<R>> Sequence<T>.sortedBy(crossinline selector: (T) -> R?): Sequence<T> = sortedWith(compareBy(selector))

inline fun <T, R : Comparable<R>> Sequence<T>.sortedByDescending(crossinline selector: (T) -> R?): Sequence<T> =
    sortedWith(compareByDescending(selector))

fun <T : Comparable<T>> Sequence<T>.sortedDescending(): Sequence<T> = sortedWith(reverseOrder())

fun <T> Sequence<T>.sortedWith(comparator: Comparator<in T>): Sequence<T> = KtoxSortedSequence(this, comparator)

// ---------------------------------------------------------------------------------------------------------------------
// Association and conversion
// ---------------------------------------------------------------------------------------------------------------------

inline fun <T, K, V> Sequence<T>.associate(transform: (T) -> Pair<K, V>): Map<K, V> = associateTo(LinkedHashMap<K, V>(), transform)

inline fun <T, K> Sequence<T>.associateBy(keySelector: (T) -> K): Map<K, T> = associateByTo(LinkedHashMap<K, T>(), keySelector)

inline fun <T, K, V> Sequence<T>.associateBy(
    keySelector: (T) -> K,
    valueTransform: (T) -> V,
): Map<K, V> = associateByTo(LinkedHashMap<K, V>(), keySelector, valueTransform)

inline fun <T, K, M : MutableMap<in K, in T>> Sequence<T>.associateByTo(
    destination: M,
    keySelector: (T) -> K,
): M {
    for (element in this) destination.put(keySelector(element), element)
    return destination
}

inline fun <T, K, V, M : MutableMap<in K, in V>> Sequence<T>.associateByTo(
    destination: M,
    keySelector: (T) -> K,
    valueTransform: (T) -> V,
): M {
    for (element in this) destination.put(keySelector(element), valueTransform(element))
    return destination
}

inline fun <T, K, V, M : MutableMap<in K, in V>> Sequence<T>.associateTo(
    destination: M,
    transform: (T) -> Pair<K, V>,
): M {
    for (element in this) {
        val pair = transform(element)
        destination.put(pair.first, pair.second)
    }
    return destination
}

inline fun <K, V> Sequence<K>.associateWith(valueSelector: (K) -> V): Map<K, V> = associateWithTo(LinkedHashMap<K, V>(), valueSelector)

inline fun <K, V, M : MutableMap<in K, in V>> Sequence<K>.associateWithTo(
    destination: M,
    valueSelector: (K) -> V,
): M {
    for (element in this) destination.put(element, valueSelector(element))
    return destination
}

fun <T, C : MutableCollection<in T>> Sequence<T>.toCollection(destination: C): C {
    for (item in this) destination.add(item)
    return destination
}

fun <T> Sequence<T>.toHashSet(): HashSet<T> = toCollection(HashSet<T>())

fun <T> Sequence<T>.toList(): List<T> = toCollection(ArrayList<T>())

fun <T> Sequence<T>.toMutableList(): MutableList<T> = toCollection(ArrayList<T>())

fun <T> Sequence<T>.toSet(): Set<T> = toCollection(LinkedHashSet<T>())

fun <T> Sequence<T>.toMutableSet(): MutableSet<T> = toCollection(LinkedHashSet<T>())

fun <T : Comparable<T>> Sequence<T>.toSortedSet(): java.util.SortedSet<T> = toCollection(sortedSetOf<T>())

fun <T> Sequence<T>.toSortedSet(comparator: Comparator<in T>): java.util.SortedSet<T> = toCollection(sortedSetOf<T>(comparator))

fun <K, V> Sequence<Pair<K, V>>.toMap(): Map<K, V> = toMap(LinkedHashMap<K, V>())

fun <K, V, M : MutableMap<in K, in V>> Sequence<Pair<K, V>>.toMap(destination: M): M {
    for (pair in this) destination.put(pair.first, pair.second)
    return destination
}

fun <T> Sequence<T>.asIterable(): Iterable<T> = KtoxSequenceIterable(this)

inline fun <T> Sequence<T>.asSequence(): Sequence<T> = this

// ---------------------------------------------------------------------------------------------------------------------
// Transformations
// ---------------------------------------------------------------------------------------------------------------------

@OverloadResolutionByLambdaReturnType
@JvmName("flatMapIterable")
fun <T, R> Sequence<T>.flatMap(transform: (T) -> Iterable<R>): Sequence<R> = KtoxFlatteningSequence(this, transform) { it.iterator() }

fun <T, R> Sequence<T>.flatMap(transform: (T) -> Sequence<R>): Sequence<R> = KtoxFlatteningSequence(this, transform) { it.iterator() }

@OverloadResolutionByLambdaReturnType
@JvmName("flatMapIndexedIterable")
fun <T, R> Sequence<T>.flatMapIndexed(transform: (index: Int, T) -> Iterable<R>): Sequence<R> =
    KtoxFlatteningIndexedSequence(this, transform) { it.iterator() }

@OverloadResolutionByLambdaReturnType
@JvmName("flatMapIndexedSequence")
fun <T, R> Sequence<T>.flatMapIndexed(transform: (index: Int, T) -> Sequence<R>): Sequence<R> =
    KtoxFlatteningIndexedSequence(this, transform) { it.iterator() }

@OverloadResolutionByLambdaReturnType
@JvmName("flatMapIndexedIterableTo")
inline fun <T, R, C : MutableCollection<in R>> Sequence<T>.flatMapIndexedTo(
    destination: C,
    transform: (index: Int, T) -> Iterable<R>,
): C {
    var index = 0
    for (element in this) destination.addAll(transform(index++, element))
    return destination
}

@OverloadResolutionByLambdaReturnType
@JvmName("flatMapIndexedSequenceTo")
inline fun <T, R, C : MutableCollection<in R>> Sequence<T>.flatMapIndexedTo(
    destination: C,
    transform: (index: Int, T) -> Sequence<R>,
): C {
    var index = 0
    for (element in this) {
        for (item in transform(index++, element)) destination.add(item)
    }
    return destination
}

@OverloadResolutionByLambdaReturnType
@JvmName("flatMapIterableTo")
inline fun <T, R, C : MutableCollection<in R>> Sequence<T>.flatMapTo(
    destination: C,
    transform: (T) -> Iterable<R>,
): C {
    for (element in this) destination.addAll(transform(element))
    return destination
}

inline fun <T, R, C : MutableCollection<in R>> Sequence<T>.flatMapTo(
    destination: C,
    transform: (T) -> Sequence<R>,
): C {
    for (element in this) {
        for (item in transform(element)) destination.add(item)
    }
    return destination
}

inline fun <T, K> Sequence<T>.groupBy(keySelector: (T) -> K): Map<K, List<T>> = groupByTo(LinkedHashMap<K, MutableList<T>>(), keySelector)

inline fun <T, K, V> Sequence<T>.groupBy(
    keySelector: (T) -> K,
    valueTransform: (T) -> V,
): Map<K, List<V>> = groupByTo(LinkedHashMap<K, MutableList<V>>(), keySelector, valueTransform)

inline fun <T, K, M : MutableMap<in K, MutableList<T>>> Sequence<T>.groupByTo(
    destination: M,
    keySelector: (T) -> K,
): M {
    for (element in this) {
        val key = keySelector(element)
        val list = destination.getOrPut(key) { ArrayList<T>() }
        list.add(element)
    }
    return destination
}

inline fun <T, K, V, M : MutableMap<in K, MutableList<V>>> Sequence<T>.groupByTo(
    destination: M,
    keySelector: (T) -> K,
    valueTransform: (T) -> V,
): M {
    for (element in this) {
        val key = keySelector(element)
        val list = destination.getOrPut(key) { ArrayList<V>() }
        list.add(valueTransform(element))
    }
    return destination
}

// The Grouping a collection's groupingBy answers, over this sequence as an Iterable: walked when an operation on it
// aggregates, and on every such operation, as Kotlin's is.
fun <T, K> Sequence<T>.groupingBy(keySelector: (T) -> K): Grouping<T, K> = asIterable().groupingBy(keySelector)

fun <T, R> Sequence<T>.map(transform: (T) -> R): Sequence<R> = KtoxTransformingSequence(this, transform)

fun <T, R> Sequence<T>.mapIndexed(transform: (index: Int, T) -> R): Sequence<R> = KtoxTransformingIndexedSequence(this, transform)

fun <T, R : Any> Sequence<T>.mapIndexedNotNull(transform: (index: Int, T) -> R?): Sequence<R> =
    KtoxTransformingIndexedSequence(this, transform).filterNotNull()

inline fun <T, R : Any, C : MutableCollection<in R>> Sequence<T>.mapIndexedNotNullTo(
    destination: C,
    transform: (index: Int, T) -> R?,
): C {
    var index = 0
    for (element in this) {
        val result = transform(index++, element)
        if (result != null) destination.add(result)
    }
    return destination
}

inline fun <T, R, C : MutableCollection<in R>> Sequence<T>.mapIndexedTo(
    destination: C,
    transform: (index: Int, T) -> R,
): C {
    var index = 0
    for (item in this) destination.add(transform(index++, item))
    return destination
}

fun <T, R : Any> Sequence<T>.mapNotNull(transform: (T) -> R?): Sequence<R> = KtoxTransformingSequence(this, transform).filterNotNull()

inline fun <T, R : Any, C : MutableCollection<in R>> Sequence<T>.mapNotNullTo(
    destination: C,
    transform: (T) -> R?,
): C {
    for (element in this) {
        val result = transform(element)
        if (result != null) destination.add(result)
    }
    return destination
}

inline fun <T, R, C : MutableCollection<in R>> Sequence<T>.mapTo(
    destination: C,
    transform: (T) -> R,
): C {
    for (item in this) destination.add(transform(item))
    return destination
}

fun <T> Sequence<T>.withIndex(): Sequence<IndexedValue<T>> = KtoxIndexingSequence(this)

fun <T> Sequence<T>.distinct(): Sequence<T> = this.distinctBy { it }

fun <T, K> Sequence<T>.distinctBy(selector: (T) -> K): Sequence<T> = KtoxDistinctSequence(this, selector)

// ---------------------------------------------------------------------------------------------------------------------
// Aggregates
// ---------------------------------------------------------------------------------------------------------------------

inline fun <T> Sequence<T>.all(predicate: (T) -> Boolean): Boolean {
    for (element in this) if (!predicate(element)) return false
    return true
}

fun <T> Sequence<T>.any(): Boolean = iterator().hasNext()

inline fun <T> Sequence<T>.any(predicate: (T) -> Boolean): Boolean {
    for (element in this) if (predicate(element)) return true
    return false
}

fun <T> Sequence<T>.count(): Int {
    var count = 0
    for (element in this) count++
    return count
}

inline fun <T> Sequence<T>.count(predicate: (T) -> Boolean): Int {
    var count = 0
    for (element in this) if (predicate(element)) count++
    return count
}

inline fun <T, R> Sequence<T>.fold(
    initial: R,
    operation: (acc: R, T) -> R,
): R {
    var accumulator = initial
    for (element in this) accumulator = operation(accumulator, element)
    return accumulator
}

inline fun <T, R> Sequence<T>.foldIndexed(
    initial: R,
    operation: (index: Int, acc: R, T) -> R,
): R {
    var index = 0
    var accumulator = initial
    for (element in this) accumulator = operation(index++, accumulator, element)
    return accumulator
}

inline fun <T> Sequence<T>.forEach(action: (T) -> Unit) {
    for (element in this) action(element)
}

inline fun <T> Sequence<T>.forEachIndexed(action: (index: Int, T) -> Unit) {
    var index = 0
    for (item in this) action(index++, item)
}

@JvmName("maxOrThrowDouble")
fun Sequence<Double>.max(): Double {
    val iterator = iterator()
    if (!iterator.hasNext()) throw NoSuchElementException()
    var max = iterator.next()
    while (iterator.hasNext()) max = maxOf(max, iterator.next())
    return max
}

@JvmName("maxOrThrowFloat")
fun Sequence<Float>.max(): Float {
    val iterator = iterator()
    if (!iterator.hasNext()) throw NoSuchElementException()
    var max = iterator.next()
    while (iterator.hasNext()) max = maxOf(max, iterator.next())
    return max
}

@JvmName("maxOrThrow")
fun <T : Comparable<T>> Sequence<T>.max(): T {
    val iterator = iterator()
    if (!iterator.hasNext()) throw NoSuchElementException()
    var max = iterator.next()
    while (iterator.hasNext()) {
        val e = iterator.next()
        if (max < e) max = e
    }
    return max
}

@JvmName("maxByOrThrow")
inline fun <T, R : Comparable<R>> Sequence<T>.maxBy(selector: (T) -> R): T {
    val iterator = iterator()
    if (!iterator.hasNext()) throw NoSuchElementException()
    var maxElem = iterator.next()
    if (!iterator.hasNext()) return maxElem
    var maxValue = selector(maxElem)
    do {
        val e = iterator.next()
        val v = selector(e)
        if (maxValue < v) {
            maxElem = e
            maxValue = v
        }
    } while (iterator.hasNext())
    return maxElem
}

inline fun <T, R : Comparable<R>> Sequence<T>.maxByOrNull(selector: (T) -> R): T? {
    val iterator = iterator()
    if (!iterator.hasNext()) return null
    var maxElem = iterator.next()
    if (!iterator.hasNext()) return maxElem
    var maxValue = selector(maxElem)
    do {
        val e = iterator.next()
        val v = selector(e)
        if (maxValue < v) {
            maxElem = e
            maxValue = v
        }
    } while (iterator.hasNext())
    return maxElem
}

@OverloadResolutionByLambdaReturnType
@JvmName("maxOfDouble")
inline fun <T> Sequence<T>.maxOf(selector: (T) -> Double): Double {
    val iterator = iterator()
    if (!iterator.hasNext()) throw NoSuchElementException()
    var maxValue = selector(iterator.next())
    while (iterator.hasNext()) maxValue = maxOf(maxValue, selector(iterator.next()))
    return maxValue
}

@OverloadResolutionByLambdaReturnType
@JvmName("maxOfFloat")
inline fun <T> Sequence<T>.maxOf(selector: (T) -> Float): Float {
    val iterator = iterator()
    if (!iterator.hasNext()) throw NoSuchElementException()
    var maxValue = selector(iterator.next())
    while (iterator.hasNext()) maxValue = maxOf(maxValue, selector(iterator.next()))
    return maxValue
}

@OverloadResolutionByLambdaReturnType
inline fun <T, R : Comparable<R>> Sequence<T>.maxOf(selector: (T) -> R): R {
    val iterator = iterator()
    if (!iterator.hasNext()) throw NoSuchElementException()
    var maxValue = selector(iterator.next())
    while (iterator.hasNext()) {
        val v = selector(iterator.next())
        if (maxValue < v) maxValue = v
    }
    return maxValue
}

@OverloadResolutionByLambdaReturnType
@JvmName("maxOfOrNullDouble")
inline fun <T> Sequence<T>.maxOfOrNull(selector: (T) -> Double): Double? {
    val iterator = iterator()
    if (!iterator.hasNext()) return null
    var maxValue = selector(iterator.next())
    while (iterator.hasNext()) maxValue = maxOf(maxValue, selector(iterator.next()))
    return maxValue
}

@OverloadResolutionByLambdaReturnType
@JvmName("maxOfOrNullFloat")
inline fun <T> Sequence<T>.maxOfOrNull(selector: (T) -> Float): Float? {
    val iterator = iterator()
    if (!iterator.hasNext()) return null
    var maxValue = selector(iterator.next())
    while (iterator.hasNext()) maxValue = maxOf(maxValue, selector(iterator.next()))
    return maxValue
}

@OverloadResolutionByLambdaReturnType
inline fun <T, R : Comparable<R>> Sequence<T>.maxOfOrNull(selector: (T) -> R): R? {
    val iterator = iterator()
    if (!iterator.hasNext()) return null
    var maxValue = selector(iterator.next())
    while (iterator.hasNext()) {
        val v = selector(iterator.next())
        if (maxValue < v) maxValue = v
    }
    return maxValue
}

inline fun <T, R> Sequence<T>.maxOfWith(
    comparator: Comparator<in R>,
    selector: (T) -> R,
): R {
    val iterator = iterator()
    if (!iterator.hasNext()) throw NoSuchElementException()
    var maxValue = selector(iterator.next())
    while (iterator.hasNext()) {
        val v = selector(iterator.next())
        if (comparator.compare(maxValue, v) < 0) maxValue = v
    }
    return maxValue
}

inline fun <T, R> Sequence<T>.maxOfWithOrNull(
    comparator: Comparator<in R>,
    selector: (T) -> R,
): R? {
    val iterator = iterator()
    if (!iterator.hasNext()) return null
    var maxValue = selector(iterator.next())
    while (iterator.hasNext()) {
        val v = selector(iterator.next())
        if (comparator.compare(maxValue, v) < 0) maxValue = v
    }
    return maxValue
}

@JvmName("maxOrNullDouble")
fun Sequence<Double>.maxOrNull(): Double? {
    val iterator = iterator()
    if (!iterator.hasNext()) return null
    var max = iterator.next()
    while (iterator.hasNext()) max = maxOf(max, iterator.next())
    return max
}

@JvmName("maxOrNullFloat")
fun Sequence<Float>.maxOrNull(): Float? {
    val iterator = iterator()
    if (!iterator.hasNext()) return null
    var max = iterator.next()
    while (iterator.hasNext()) max = maxOf(max, iterator.next())
    return max
}

fun <T : Comparable<T>> Sequence<T>.maxOrNull(): T? {
    val iterator = iterator()
    if (!iterator.hasNext()) return null
    var max = iterator.next()
    while (iterator.hasNext()) {
        val e = iterator.next()
        if (max < e) max = e
    }
    return max
}

@JvmName("maxWithOrThrow")
fun <T> Sequence<T>.maxWith(comparator: Comparator<in T>): T {
    val iterator = iterator()
    if (!iterator.hasNext()) throw NoSuchElementException()
    var max = iterator.next()
    while (iterator.hasNext()) {
        val e = iterator.next()
        if (comparator.compare(max, e) < 0) max = e
    }
    return max
}

fun <T> Sequence<T>.maxWithOrNull(comparator: Comparator<in T>): T? {
    val iterator = iterator()
    if (!iterator.hasNext()) return null
    var max = iterator.next()
    while (iterator.hasNext()) {
        val e = iterator.next()
        if (comparator.compare(max, e) < 0) max = e
    }
    return max
}

@JvmName("minOrThrowDouble")
fun Sequence<Double>.min(): Double {
    val iterator = iterator()
    if (!iterator.hasNext()) throw NoSuchElementException()
    var min = iterator.next()
    while (iterator.hasNext()) min = minOf(min, iterator.next())
    return min
}

@JvmName("minOrThrowFloat")
fun Sequence<Float>.min(): Float {
    val iterator = iterator()
    if (!iterator.hasNext()) throw NoSuchElementException()
    var min = iterator.next()
    while (iterator.hasNext()) min = minOf(min, iterator.next())
    return min
}

@JvmName("minOrThrow")
fun <T : Comparable<T>> Sequence<T>.min(): T {
    val iterator = iterator()
    if (!iterator.hasNext()) throw NoSuchElementException()
    var min = iterator.next()
    while (iterator.hasNext()) {
        val e = iterator.next()
        if (min > e) min = e
    }
    return min
}

@JvmName("minByOrThrow")
inline fun <T, R : Comparable<R>> Sequence<T>.minBy(selector: (T) -> R): T {
    val iterator = iterator()
    if (!iterator.hasNext()) throw NoSuchElementException()
    var minElem = iterator.next()
    if (!iterator.hasNext()) return minElem
    var minValue = selector(minElem)
    do {
        val e = iterator.next()
        val v = selector(e)
        if (minValue > v) {
            minElem = e
            minValue = v
        }
    } while (iterator.hasNext())
    return minElem
}

inline fun <T, R : Comparable<R>> Sequence<T>.minByOrNull(selector: (T) -> R): T? {
    val iterator = iterator()
    if (!iterator.hasNext()) return null
    var minElem = iterator.next()
    if (!iterator.hasNext()) return minElem
    var minValue = selector(minElem)
    do {
        val e = iterator.next()
        val v = selector(e)
        if (minValue > v) {
            minElem = e
            minValue = v
        }
    } while (iterator.hasNext())
    return minElem
}

@OverloadResolutionByLambdaReturnType
@JvmName("minOfDouble")
inline fun <T> Sequence<T>.minOf(selector: (T) -> Double): Double {
    val iterator = iterator()
    if (!iterator.hasNext()) throw NoSuchElementException()
    var minValue = selector(iterator.next())
    while (iterator.hasNext()) minValue = minOf(minValue, selector(iterator.next()))
    return minValue
}

@OverloadResolutionByLambdaReturnType
@JvmName("minOfFloat")
inline fun <T> Sequence<T>.minOf(selector: (T) -> Float): Float {
    val iterator = iterator()
    if (!iterator.hasNext()) throw NoSuchElementException()
    var minValue = selector(iterator.next())
    while (iterator.hasNext()) minValue = minOf(minValue, selector(iterator.next()))
    return minValue
}

@OverloadResolutionByLambdaReturnType
inline fun <T, R : Comparable<R>> Sequence<T>.minOf(selector: (T) -> R): R {
    val iterator = iterator()
    if (!iterator.hasNext()) throw NoSuchElementException()
    var minValue = selector(iterator.next())
    while (iterator.hasNext()) {
        val v = selector(iterator.next())
        if (minValue > v) minValue = v
    }
    return minValue
}

@OverloadResolutionByLambdaReturnType
@JvmName("minOfOrNullDouble")
inline fun <T> Sequence<T>.minOfOrNull(selector: (T) -> Double): Double? {
    val iterator = iterator()
    if (!iterator.hasNext()) return null
    var minValue = selector(iterator.next())
    while (iterator.hasNext()) minValue = minOf(minValue, selector(iterator.next()))
    return minValue
}

@OverloadResolutionByLambdaReturnType
@JvmName("minOfOrNullFloat")
inline fun <T> Sequence<T>.minOfOrNull(selector: (T) -> Float): Float? {
    val iterator = iterator()
    if (!iterator.hasNext()) return null
    var minValue = selector(iterator.next())
    while (iterator.hasNext()) minValue = minOf(minValue, selector(iterator.next()))
    return minValue
}

@OverloadResolutionByLambdaReturnType
inline fun <T, R : Comparable<R>> Sequence<T>.minOfOrNull(selector: (T) -> R): R? {
    val iterator = iterator()
    if (!iterator.hasNext()) return null
    var minValue = selector(iterator.next())
    while (iterator.hasNext()) {
        val v = selector(iterator.next())
        if (minValue > v) minValue = v
    }
    return minValue
}

inline fun <T, R> Sequence<T>.minOfWith(
    comparator: Comparator<in R>,
    selector: (T) -> R,
): R {
    val iterator = iterator()
    if (!iterator.hasNext()) throw NoSuchElementException()
    var minValue = selector(iterator.next())
    while (iterator.hasNext()) {
        val v = selector(iterator.next())
        if (comparator.compare(minValue, v) > 0) minValue = v
    }
    return minValue
}

inline fun <T, R> Sequence<T>.minOfWithOrNull(
    comparator: Comparator<in R>,
    selector: (T) -> R,
): R? {
    val iterator = iterator()
    if (!iterator.hasNext()) return null
    var minValue = selector(iterator.next())
    while (iterator.hasNext()) {
        val v = selector(iterator.next())
        if (comparator.compare(minValue, v) > 0) minValue = v
    }
    return minValue
}

@JvmName("minOrNullDouble")
fun Sequence<Double>.minOrNull(): Double? {
    val iterator = iterator()
    if (!iterator.hasNext()) return null
    var min = iterator.next()
    while (iterator.hasNext()) min = minOf(min, iterator.next())
    return min
}

@JvmName("minOrNullFloat")
fun Sequence<Float>.minOrNull(): Float? {
    val iterator = iterator()
    if (!iterator.hasNext()) return null
    var min = iterator.next()
    while (iterator.hasNext()) min = minOf(min, iterator.next())
    return min
}

fun <T : Comparable<T>> Sequence<T>.minOrNull(): T? {
    val iterator = iterator()
    if (!iterator.hasNext()) return null
    var min = iterator.next()
    while (iterator.hasNext()) {
        val e = iterator.next()
        if (min > e) min = e
    }
    return min
}

@JvmName("minWithOrThrow")
fun <T> Sequence<T>.minWith(comparator: Comparator<in T>): T {
    val iterator = iterator()
    if (!iterator.hasNext()) throw NoSuchElementException()
    var min = iterator.next()
    while (iterator.hasNext()) {
        val e = iterator.next()
        if (comparator.compare(min, e) > 0) min = e
    }
    return min
}

fun <T> Sequence<T>.minWithOrNull(comparator: Comparator<in T>): T? {
    val iterator = iterator()
    if (!iterator.hasNext()) return null
    var min = iterator.next()
    while (iterator.hasNext()) {
        val e = iterator.next()
        if (comparator.compare(min, e) > 0) min = e
    }
    return min
}

fun <T> Sequence<T>.none(): Boolean = !iterator().hasNext()

inline fun <T> Sequence<T>.none(predicate: (T) -> Boolean): Boolean {
    for (element in this) if (predicate(element)) return false
    return true
}

fun <T> Sequence<T>.onEach(action: (T) -> Unit): Sequence<T> =
    map {
        action(it)
        it
    }

fun <T> Sequence<T>.onEachIndexed(action: (index: Int, T) -> Unit): Sequence<T> =
    mapIndexed { index, element ->
        action(index, element)
        element
    }

inline fun <S, T : S> Sequence<T>.reduce(operation: (acc: S, T) -> S): S {
    val iterator = this.iterator()
    if (!iterator.hasNext()) throw UnsupportedOperationException("Empty sequence can't be reduced.")
    var accumulator: S = iterator.next()
    while (iterator.hasNext()) accumulator = operation(accumulator, iterator.next())
    return accumulator
}

inline fun <S, T : S> Sequence<T>.reduceIndexed(operation: (index: Int, acc: S, T) -> S): S {
    val iterator = this.iterator()
    if (!iterator.hasNext()) throw UnsupportedOperationException("Empty sequence can't be reduced.")
    var index = 1
    var accumulator: S = iterator.next()
    while (iterator.hasNext()) accumulator = operation(index++, accumulator, iterator.next())
    return accumulator
}

inline fun <S, T : S> Sequence<T>.reduceIndexedOrNull(operation: (index: Int, acc: S, T) -> S): S? {
    val iterator = this.iterator()
    if (!iterator.hasNext()) return null
    var index = 1
    var accumulator: S = iterator.next()
    while (iterator.hasNext()) accumulator = operation(index++, accumulator, iterator.next())
    return accumulator
}

inline fun <S, T : S> Sequence<T>.reduceOrNull(operation: (acc: S, T) -> S): S? {
    val iterator = this.iterator()
    if (!iterator.hasNext()) return null
    var accumulator: S = iterator.next()
    while (iterator.hasNext()) accumulator = operation(accumulator, iterator.next())
    return accumulator
}

fun <T, R> Sequence<T>.runningFold(
    initial: R,
    operation: (acc: R, T) -> R,
): Sequence<R> = KtoxRunningFoldSequence(this, initial) { _, acc, element -> operation(acc, element) }

fun <T, R> Sequence<T>.runningFoldIndexed(
    initial: R,
    operation: (index: Int, acc: R, T) -> R,
): Sequence<R> = KtoxRunningFoldSequence(this, initial, operation)

fun <S, T : S> Sequence<T>.runningReduce(operation: (acc: S, T) -> S): Sequence<S> =
    KtoxRunningReduceSequence<S, T>(this) { _, acc, element -> operation(acc, element) }

fun <S, T : S> Sequence<T>.runningReduceIndexed(operation: (index: Int, acc: S, T) -> S): Sequence<S> =
    KtoxRunningReduceSequence<S, T>(this, operation)

fun <T, R> Sequence<T>.scan(
    initial: R,
    operation: (acc: R, T) -> R,
): Sequence<R> = runningFold(initial, operation)

fun <T, R> Sequence<T>.scanIndexed(
    initial: R,
    operation: (index: Int, acc: R, T) -> R,
): Sequence<R> = runningFoldIndexed(initial, operation)

@Deprecated("Use sumOf instead.", ReplaceWith("this.sumOf(selector)"))
inline fun <T> Sequence<T>.sumBy(selector: (T) -> Int): Int {
    var sum = 0
    for (element in this) sum += selector(element)
    return sum
}

@Deprecated("Use sumOf instead.", ReplaceWith("this.sumOf(selector)"))
inline fun <T> Sequence<T>.sumByDouble(selector: (T) -> Double): Double {
    var sum = 0.0
    for (element in this) sum += selector(element)
    return sum
}

@OverloadResolutionByLambdaReturnType
@JvmName("sumOfDouble")
inline fun <T> Sequence<T>.sumOf(selector: (T) -> Double): Double {
    var sum = 0.0
    for (element in this) sum += selector(element)
    return sum
}

@JvmName("sumOfInt")
inline fun <T> Sequence<T>.sumOf(selector: (T) -> Int): Int {
    var sum = 0
    for (element in this) sum += selector(element)
    return sum
}

@OverloadResolutionByLambdaReturnType
@JvmName("sumOfLong")
inline fun <T> Sequence<T>.sumOf(selector: (T) -> Long): Long {
    var sum = 0L
    for (element in this) sum += selector(element)
    return sum
}

@JvmName("averageOfByte")
fun Sequence<Byte>.average(): Double {
    var sum = 0.0
    var count = 0
    for (element in this) {
        sum += element
        count++
    }
    return if (count == 0) Double.NaN else sum / count
}

@JvmName("averageOfShort")
fun Sequence<Short>.average(): Double {
    var sum = 0.0
    var count = 0
    for (element in this) {
        sum += element
        count++
    }
    return if (count == 0) Double.NaN else sum / count
}

@JvmName("averageOfInt")
fun Sequence<Int>.average(): Double {
    var sum = 0.0
    var count = 0
    for (element in this) {
        sum += element
        count++
    }
    return if (count == 0) Double.NaN else sum / count
}

@JvmName("averageOfLong")
fun Sequence<Long>.average(): Double {
    var sum = 0.0
    var count = 0
    for (element in this) {
        sum += element
        count++
    }
    return if (count == 0) Double.NaN else sum / count
}

@JvmName("averageOfFloat")
fun Sequence<Float>.average(): Double {
    var sum = 0.0
    var count = 0
    for (element in this) {
        sum += element
        count++
    }
    return if (count == 0) Double.NaN else sum / count
}

@JvmName("averageOfDouble")
fun Sequence<Double>.average(): Double {
    var sum = 0.0
    var count = 0
    for (element in this) {
        sum += element
        count++
    }
    return if (count == 0) Double.NaN else sum / count
}

@JvmName("sumOfByte")
fun Sequence<Byte>.sum(): Int {
    var sum = 0
    for (element in this) sum += element
    return sum
}

@JvmName("sumOfShort")
fun Sequence<Short>.sum(): Int {
    var sum = 0
    for (element in this) sum += element
    return sum
}

@JvmName("sumOfInt")
fun Sequence<Int>.sum(): Int {
    var sum = 0
    for (element in this) sum += element
    return sum
}

@JvmName("sumOfLong")
fun Sequence<Long>.sum(): Long {
    var sum = 0L
    for (element in this) sum += element
    return sum
}

@JvmName("sumOfFloat")
fun Sequence<Float>.sum(): Float {
    var sum = 0.0f
    for (element in this) sum += element
    return sum
}

@JvmName("sumOfDouble")
fun Sequence<Double>.sum(): Double {
    var sum = 0.0
    for (element in this) sum += element
    return sum
}

fun <T : Any> Sequence<T?>.requireNoNulls(): Sequence<T> = map { it ?: throw IllegalArgumentException("null element found in $this.") }

// ---------------------------------------------------------------------------------------------------------------------
// Windows, algebra and strings
// ---------------------------------------------------------------------------------------------------------------------

fun <T> Sequence<T>.chunked(size: Int): Sequence<List<T>> = windowed(size, size, partialWindows = true)

fun <T, R> Sequence<T>.chunked(
    size: Int,
    transform: (List<T>) -> R,
): Sequence<R> = windowed(size, size, partialWindows = true, transform = transform)

fun <T> Sequence<T>.windowed(
    size: Int,
    step: Int = 1,
    partialWindows: Boolean = false,
): Sequence<List<T>> = KtoxWindowedSequence(this, ktoxWindowSize(size, step), step, partialWindows)

fun <T, R> Sequence<T>.windowed(
    size: Int,
    step: Int = 1,
    partialWindows: Boolean = false,
    transform: (List<T>) -> R,
): Sequence<R> = KtoxWindowedSequence(this, ktoxWindowSize(size, step), step, partialWindows).map(transform)

/** Kotlin's check of a window's size and step: [size], when both are greater than zero. */
fun ktoxWindowSize(
    size: Int,
    step: Int,
): Int {
    require(size > 0 && step > 0) {
        if (size != step) {
            "Both size $size and step $step must be greater than zero."
        } else {
            "size $size must be greater than zero."
        }
    }
    return size
}

operator fun <T> Sequence<T>.minus(element: T): Sequence<T> = KtoxMinusElementSequence(this, element)

operator fun <T> Sequence<T>.minus(elements: Array<out T>): Sequence<T> {
    if (elements.isEmpty()) return this
    return KtoxIteratorFactorySequence { this.filterNot { it in elements }.iterator() }
}

operator fun <T> Sequence<T>.minus(elements: Iterable<T>): Sequence<T> =
    KtoxIteratorFactorySequence {
        val other = elements.toList()
        if (other.isEmpty()) this.iterator() else this.filterNot { it in other }.iterator()
    }

operator fun <T> Sequence<T>.minus(elements: Sequence<T>): Sequence<T> =
    KtoxIteratorFactorySequence {
        val other = elements.toList()
        if (other.isEmpty()) this.iterator() else this.filterNot { it in other }.iterator()
    }

inline fun <T> Sequence<T>.minusElement(element: T): Sequence<T> = minus(element)

inline fun <T> Sequence<T>.partition(predicate: (T) -> Boolean): Pair<List<T>, List<T>> {
    val first = ArrayList<T>()
    val second = ArrayList<T>()
    for (element in this) {
        if (predicate(element)) first.add(element) else second.add(element)
    }
    return Pair(first, second)
}

operator fun <T> Sequence<T>.plus(element: T): Sequence<T> = sequenceOf(this, sequenceOf(element)).flatten()

operator fun <T> Sequence<T>.plus(elements: Array<out T>): Sequence<T> = this.plus(elements.asList())

operator fun <T> Sequence<T>.plus(elements: Iterable<T>): Sequence<T> = sequenceOf(this, elements.asSequence()).flatten()

operator fun <T> Sequence<T>.plus(elements: Sequence<T>): Sequence<T> = sequenceOf(this, elements).flatten()

inline fun <T> Sequence<T>.plusElement(element: T): Sequence<T> = plus(element)

infix fun <T, R> Sequence<T>.zip(other: Sequence<R>): Sequence<Pair<T, R>> = KtoxMergingSequence(this, other) { t1, t2 -> Pair(t1, t2) }

fun <T, R, V> Sequence<T>.zip(
    other: Sequence<R>,
    transform: (a: T, b: R) -> V,
): Sequence<V> = KtoxMergingSequence(this, other, transform)

fun <T> Sequence<T>.zipWithNext(): Sequence<Pair<T, T>> = zipWithNext { a, b -> Pair(a, b) }

fun <T, R> Sequence<T>.zipWithNext(transform: (a: T, b: T) -> R): Sequence<R> = KtoxZipWithNextSequence(this, transform)

fun <T, A : Appendable> Sequence<T>.joinTo(
    buffer: A,
    separator: CharSequence = ", ",
    prefix: CharSequence = "",
    postfix: CharSequence = "",
    limit: Int = -1,
    truncated: CharSequence = "...",
    transform: ((T) -> CharSequence)? = null,
): A {
    buffer.append(prefix)
    var count = 0
    for (element in this) {
        if (++count > 1) buffer.append(separator)
        if (limit < 0 || count <= limit) {
            when {
                transform != null -> buffer.append(transform(element))
                element == null -> buffer.append("null")
                element is CharSequence -> buffer.append(element)
                element is Char -> buffer.append(element)
                else -> buffer.append(element.toString())
            }
        } else {
            break
        }
    }
    if (limit >= 0 && count > limit) buffer.append(truncated)
    buffer.append(postfix)
    return buffer
}

fun <T> Sequence<T>.joinToString(
    separator: CharSequence = ", ",
    prefix: CharSequence = "",
    postfix: CharSequence = "",
    limit: Int = -1,
    truncated: CharSequence = "...",
    transform: ((T) -> CharSequence)? = null,
): String = joinTo(StringBuilder(), separator, prefix, postfix, limit, truncated, transform).toString()

fun CharSequence.lineSequence(): Sequence<String> = splitToSequence("\r\n", "\n", "\r")

fun CharSequence.splitToSequence(
    vararg delimiters: String,
    ignoreCase: Boolean = false,
    limit: Int = 0,
): Sequence<String> = split(*delimiters, ignoreCase = ignoreCase, limit = limit).asSequence()

fun CharSequence.splitToSequence(
    vararg delimiters: Char,
    ignoreCase: Boolean = false,
    limit: Int = 0,
): Sequence<String> = split(*delimiters, ignoreCase = ignoreCase, limit = limit).asSequence()

fun CharSequence.splitToSequence(
    regex: Regex,
    limit: Int = 0,
): Sequence<String> = regex.split(this, limit).asSequence()

fun CharSequence.chunkedSequence(size: Int): Sequence<String> = chunkedSequence(size) { it.toString() }

fun <R> CharSequence.chunkedSequence(
    size: Int,
    transform: (CharSequence) -> R,
): Sequence<R> = windowedSequence(size, size, partialWindows = true, transform = transform)

fun CharSequence.windowedSequence(
    size: Int,
    step: Int = 1,
    partialWindows: Boolean = false,
): Sequence<String> = windowedSequence(size, step, partialWindows) { it.toString() }

fun <R> CharSequence.windowedSequence(
    size: Int,
    step: Int = 1,
    partialWindows: Boolean = false,
    transform: (CharSequence) -> R,
): Sequence<R> {
    ktoxWindowSize(size, step)
    val text = this
    val last = if (partialWindows) text.length - 1 else text.length - size
    return KtoxIteratorFactorySequence { KtoxStringWindowIterator(text, size, step, last) }.map(transform)
}

// ---------------------------------------------------------------------------------------------------------------------
// Collections and maps given a sequence
// ---------------------------------------------------------------------------------------------------------------------

fun <T> MutableCollection<in T>.addAll(elements: Sequence<T>): Boolean {
    var result = false
    for (item in elements) {
        if (add(item)) result = true
    }
    return result
}

fun <T> MutableCollection<in T>.removeAll(elements: Sequence<T>): Boolean {
    val list = elements.toList()
    return list.isNotEmpty() && removeAll(list)
}

fun <T> MutableCollection<in T>.retainAll(elements: Sequence<T>): Boolean {
    val list = elements.toList()
    if (list.isNotEmpty()) return retainAll(list)
    val result = !isEmpty()
    clear()
    return result
}

inline operator fun <T> MutableCollection<in T>.plusAssign(elements: Sequence<T>) {
    this.addAll(elements)
}

inline operator fun <T> MutableCollection<in T>.minusAssign(elements: Sequence<T>) {
    this.removeAll(elements)
}

operator fun <T> Iterable<T>.plus(elements: Sequence<T>): List<T> {
    val result = ArrayList<T>()
    result.addAll(this)
    result.addAll(elements)
    return result
}

operator fun <T> Collection<T>.plus(elements: Sequence<T>): List<T> {
    val result = ArrayList<T>()
    result.addAll(this)
    result.addAll(elements)
    return result
}

operator fun <T> Iterable<T>.minus(elements: Sequence<T>): List<T> {
    val other = elements.toList()
    if (other.isEmpty()) return this.toList()
    return this.filterNot { it in other }
}

operator fun <T> Set<T>.plus(elements: Sequence<T>): Set<T> {
    val result = LinkedHashSet<T>()
    result.addAll(this)
    result.addAll(elements)
    return result
}

operator fun <T> Set<T>.minus(elements: Sequence<T>): Set<T> {
    val result = LinkedHashSet<T>()
    result.addAll(this)
    result.removeAll(elements)
    return result
}

operator fun <K, V> Map<out K, V>.plus(pairs: Sequence<Pair<K, V>>): Map<K, V> {
    val result = LinkedHashMap<K, V>()
    result.putAll(this)
    result.putAll(pairs)
    return result
}

operator fun <K, V> Map<out K, V>.minus(keys: Sequence<K>): Map<K, V> {
    val result = LinkedHashMap<K, V>()
    result.putAll(this)
    for (key in keys) result.remove(key)
    return result
}

fun <K, V> MutableMap<in K, in V>.putAll(pairs: Sequence<Pair<K, V>>) {
    for (pair in pairs) put(pair.first, pair.second)
}

inline operator fun <K, V> MutableMap<in K, in V>.plusAssign(pairs: Sequence<Pair<K, V>>) {
    putAll(pairs)
}

inline operator fun <K, V> MutableMap<K, V>.minusAssign(keys: Sequence<K>) {
    for (key in keys) remove(key)
}

// ---------------------------------------------------------------------------------------------------------------------
// The sequences
// ---------------------------------------------------------------------------------------------------------------------

class KtoxIteratorFactorySequence<T>(
    private val factory: () -> Iterator<T>,
) : Sequence<T> {
    override fun iterator(): Iterator<T> = factory()
}

class KtoxSequenceIterable<T>(
    private val sequence: Sequence<T>,
) : Iterable<T> {
    override fun iterator(): Iterator<T> = sequence.iterator()
}

class KtoxEmptySequence<T> : Sequence<T> {
    override fun iterator(): Iterator<T> = KtoxEmptyIterator()
}

class KtoxEmptyIterator<T> : Iterator<T> {
    override fun hasNext(): Boolean = false

    override fun next(): T = throw NoSuchElementException()
}

class KtoxConstrainedOnceSequence<T>(
    sequence: Sequence<T>,
) : Sequence<T> {
    private var source: Sequence<T>? = sequence

    override fun iterator(): Iterator<T> {
        val sequence = source ?: throw IllegalStateException("This sequence can be consumed only once.")
        source = null
        return sequence.iterator()
    }
}

class KtoxGeneratorSequence<T : Any>(
    private val getInitialValue: () -> T?,
    private val getNextValue: (T) -> T?,
) : Sequence<T> {
    override fun iterator(): Iterator<T> = KtoxGeneratorIterator(getInitialValue, getNextValue)
}

class KtoxGeneratorIterator<T : Any>(
    private val getInitialValue: () -> T?,
    private val getNextValue: (T) -> T?,
) : Iterator<T> {
    private var nextItem: T? = null

    // -2 for initial unknown, -1 for next unknown, 0 for done, 1 for continue
    private var nextState: Int = -2

    private fun calcNext() {
        val item = if (nextState == -2) getInitialValue() else getNextValue(nextItem!!)
        nextItem = item
        nextState = if (item == null) 0 else 1
    }

    override fun next(): T {
        if (nextState < 0) calcNext()
        if (nextState == 0) throw NoSuchElementException()
        val result = nextItem as T
        nextState = -1
        return result
    }

    override fun hasNext(): Boolean {
        if (nextState < 0) calcNext()
        return nextState == 1
    }
}

class KtoxTransformingSequence<T, R>(
    private val sequence: Sequence<T>,
    private val transformer: (T) -> R,
) : Sequence<R> {
    override fun iterator(): Iterator<R> = KtoxTransformingIterator(sequence.iterator(), transformer)
}

class KtoxTransformingIterator<T, R>(
    private val iterator: Iterator<T>,
    private val transformer: (T) -> R,
) : Iterator<R> {
    override fun next(): R = transformer(iterator.next())

    override fun hasNext(): Boolean = iterator.hasNext()
}

class KtoxTransformingIndexedSequence<T, R>(
    private val sequence: Sequence<T>,
    private val transformer: (Int, T) -> R,
) : Sequence<R> {
    override fun iterator(): Iterator<R> = KtoxTransformingIndexedIterator(sequence.iterator(), transformer)
}

class KtoxTransformingIndexedIterator<T, R>(
    private val iterator: Iterator<T>,
    private val transformer: (Int, T) -> R,
) : Iterator<R> {
    private var index = 0

    override fun next(): R = transformer(index++, iterator.next())

    override fun hasNext(): Boolean = iterator.hasNext()
}

class KtoxIndexingSequence<T>(
    private val sequence: Sequence<T>,
) : Sequence<IndexedValue<T>> {
    override fun iterator(): Iterator<IndexedValue<T>> = KtoxIndexingIterator(sequence.iterator())
}

class KtoxIndexingIterator<T>(
    private val iterator: Iterator<T>,
) : Iterator<IndexedValue<T>> {
    private var index = 0

    override fun next(): IndexedValue<T> = IndexedValue(index++, iterator.next())

    override fun hasNext(): Boolean = iterator.hasNext()
}

class KtoxMergingSequence<T1, T2, V>(
    private val sequence1: Sequence<T1>,
    private val sequence2: Sequence<T2>,
    private val transform: (T1, T2) -> V,
) : Sequence<V> {
    override fun iterator(): Iterator<V> = KtoxMergingIterator(sequence1.iterator(), sequence2.iterator(), transform)
}

class KtoxMergingIterator<T1, T2, V>(
    private val iterator1: Iterator<T1>,
    private val iterator2: Iterator<T2>,
    private val transform: (T1, T2) -> V,
) : Iterator<V> {
    override fun next(): V = transform(iterator1.next(), iterator2.next())

    override fun hasNext(): Boolean = iterator1.hasNext() && iterator2.hasNext()
}

class KtoxFilteringSequence<T>(
    private val sequence: Sequence<T>,
    private val sendWhen: Boolean,
    private val predicate: (T) -> Boolean,
) : Sequence<T> {
    override fun iterator(): Iterator<T> = KtoxFilteringIterator(sequence.iterator(), sendWhen, predicate)
}

class KtoxFilteringIterator<T>(
    private val iterator: Iterator<T>,
    private val sendWhen: Boolean,
    private val predicate: (T) -> Boolean,
) : Iterator<T> {
    // -1 for unknown, 0 for done, 1 for continue
    private var nextState: Int = -1
    private var nextItem: T? = null

    private fun calcNext() {
        while (iterator.hasNext()) {
            val item = iterator.next()
            if (predicate(item) == sendWhen) {
                nextItem = item
                nextState = 1
                return
            }
        }
        nextState = 0
    }

    override fun next(): T {
        if (nextState == -1) calcNext()
        if (nextState == 0) throw NoSuchElementException()
        val result = nextItem
        nextItem = null
        nextState = -1
        return result as T
    }

    override fun hasNext(): Boolean {
        if (nextState == -1) calcNext()
        return nextState == 1
    }
}

class KtoxFlatteningSequence<T, R, E>(
    private val sequence: Sequence<T>,
    private val transformer: (T) -> R,
    private val iterator: (R) -> Iterator<E>,
) : Sequence<E> {
    override fun iterator(): Iterator<E> = KtoxFlatteningIterator(sequence.iterator()) { _, element -> iterator(transformer(element)) }
}

class KtoxFlatteningIndexedSequence<T, C, R>(
    private val sequence: Sequence<T>,
    private val transform: (Int, T) -> C,
    private val iterator: (C) -> Iterator<R>,
) : Sequence<R> {
    override fun iterator(): Iterator<R> = KtoxFlatteningIterator(sequence.iterator()) { index, element -> iterator(transform(index, element)) }
}

/** Each element's own elements in turn, as [itemsOf] answers them for it and its index. */
class KtoxFlatteningIterator<T, E>(
    private val iterator: Iterator<T>,
    private val itemsOf: (Int, T) -> Iterator<E>,
) : Iterator<E> {
    private var itemIterator: Iterator<E>? = null
    private var index = 0

    // 0 for undefined, 1 for ready, 2 for done
    private var state = 0

    override fun next(): E {
        if (state == 2) throw NoSuchElementException()
        if (state == 0 && !ensureItemIterator()) throw NoSuchElementException()
        state = 0
        return itemIterator!!.next()
    }

    override fun hasNext(): Boolean {
        if (state == 1) return true
        if (state == 2) return false
        return ensureItemIterator()
    }

    private fun ensureItemIterator(): Boolean {
        val current = itemIterator
        if (current != null && current.hasNext()) {
            state = 1
            return true
        }
        while (iterator.hasNext()) {
            val element = iterator.next()
            val nextItemIterator = itemsOf(index++, element)
            if (nextItemIterator.hasNext()) {
                itemIterator = nextItemIterator
                state = 1
                return true
            }
        }
        state = 2
        itemIterator = null
        return false
    }
}

class KtoxTakeSequence<T>(
    private val sequence: Sequence<T>,
    private val count: Int,
) : Sequence<T> {
    override fun iterator(): Iterator<T> = KtoxTakeIterator(sequence.iterator(), count)
}

class KtoxTakeIterator<T>(
    private val iterator: Iterator<T>,
    private var left: Int,
) : Iterator<T> {
    override fun next(): T {
        if (left == 0) throw NoSuchElementException()
        left--
        return iterator.next()
    }

    override fun hasNext(): Boolean = left > 0 && iterator.hasNext()
}

class KtoxTakeWhileSequence<T>(
    private val sequence: Sequence<T>,
    private val predicate: (T) -> Boolean,
) : Sequence<T> {
    override fun iterator(): Iterator<T> = KtoxTakeWhileIterator(sequence.iterator(), predicate)
}

class KtoxTakeWhileIterator<T>(
    private val iterator: Iterator<T>,
    private val predicate: (T) -> Boolean,
) : Iterator<T> {
    // -1 for unknown, 0 for done, 1 for continue
    private var nextState: Int = -1
    private var nextItem: T? = null

    private fun calcNext() {
        if (iterator.hasNext()) {
            val item = iterator.next()
            if (predicate(item)) {
                nextState = 1
                nextItem = item
                return
            }
        }
        nextState = 0
    }

    override fun next(): T {
        if (nextState == -1) calcNext()
        if (nextState == 0) throw NoSuchElementException()
        val result = nextItem as T
        nextItem = null
        nextState = -1
        return result
    }

    override fun hasNext(): Boolean {
        if (nextState == -1) calcNext()
        return nextState == 1
    }
}

class KtoxDropSequence<T>(
    private val sequence: Sequence<T>,
    private val count: Int,
) : Sequence<T> {
    override fun iterator(): Iterator<T> = KtoxDropIterator(sequence.iterator(), count)
}

class KtoxDropIterator<T>(
    private val iterator: Iterator<T>,
    private var left: Int,
) : Iterator<T> {
    private fun drop() {
        while (left > 0 && iterator.hasNext()) {
            iterator.next()
            left--
        }
    }

    override fun next(): T {
        drop()
        return iterator.next()
    }

    override fun hasNext(): Boolean {
        drop()
        return iterator.hasNext()
    }
}

class KtoxDropWhileSequence<T>(
    private val sequence: Sequence<T>,
    private val predicate: (T) -> Boolean,
) : Sequence<T> {
    override fun iterator(): Iterator<T> = KtoxDropWhileIterator(sequence.iterator(), predicate)
}

class KtoxDropWhileIterator<T>(
    private val iterator: Iterator<T>,
    private val predicate: (T) -> Boolean,
) : Iterator<T> {
    // -1 for not dropping, 1 for nextItem, 0 for normal iteration
    private var dropState: Int = -1
    private var nextItem: T? = null

    private fun drop() {
        while (iterator.hasNext()) {
            val item = iterator.next()
            if (!predicate(item)) {
                nextItem = item
                dropState = 1
                return
            }
        }
        dropState = 0
    }

    override fun next(): T {
        if (dropState == -1) drop()
        if (dropState == 1) {
            val result = nextItem as T
            nextItem = null
            dropState = 0
            return result
        }
        return iterator.next()
    }

    override fun hasNext(): Boolean {
        if (dropState == -1) drop()
        return dropState == 1 || iterator.hasNext()
    }
}

class KtoxDistinctSequence<T, K>(
    private val source: Sequence<T>,
    private val keySelector: (T) -> K,
) : Sequence<T> {
    override fun iterator(): Iterator<T> = KtoxDistinctIterator(source.iterator(), keySelector)
}

class KtoxDistinctIterator<T, K>(
    private val source: Iterator<T>,
    private val keySelector: (T) -> K,
) : Iterator<T> {
    private val observed = HashSet<K>()

    // -1 for unknown, 0 for done, 1 for ready
    private var state = -1
    private var nextItem: T? = null

    private fun computeNext() {
        while (source.hasNext()) {
            val next = source.next()
            if (observed.add(keySelector(next))) {
                nextItem = next
                state = 1
                return
            }
        }
        state = 0
    }

    override fun hasNext(): Boolean {
        if (state == -1) computeNext()
        return state == 1
    }

    override fun next(): T {
        if (!hasNext()) throw NoSuchElementException()
        state = -1
        val result = nextItem as T
        nextItem = null
        return result
    }
}

class KtoxSortedSequence<T>(
    private val source: Sequence<T>,
    private val comparator: Comparator<in T>,
) : Sequence<T> {
    override fun iterator(): Iterator<T> {
        val sortedList = source.toMutableList()
        sortedList.sortWith(comparator)
        return sortedList.iterator()
    }
}

class KtoxIfEmptySequence<T>(
    private val source: Sequence<T>,
    private val defaultValue: () -> Sequence<T>,
) : Sequence<T> {
    override fun iterator(): Iterator<T> {
        val iterator = source.iterator()
        return if (iterator.hasNext()) iterator else defaultValue().iterator()
    }
}

class KtoxShuffledSequence<T>(
    private val source: Sequence<T>,
    private val random: Random,
) : Sequence<T> {
    override fun iterator(): Iterator<T> = KtoxShuffledIterator(source, random)
}

class KtoxShuffledIterator<T>(
    private val source: Sequence<T>,
    private val random: Random,
) : Iterator<T> {
    private var buffer: MutableList<T>? = null

    private fun buffer(): MutableList<T> = buffer ?: source.toMutableList().also { buffer = it }

    override fun hasNext(): Boolean = buffer().isNotEmpty()

    override fun next(): T {
        val buffer = buffer()
        if (buffer.isEmpty()) throw NoSuchElementException()
        val j = random.nextInt(buffer.size)
        val last = buffer.removeAt(buffer.size - 1)
        return if (j < buffer.size) buffer.set(j, last) else last
    }
}

class KtoxMinusElementSequence<T>(
    private val source: Sequence<T>,
    private val element: T,
) : Sequence<T> {
    override fun iterator(): Iterator<T> {
        var removed = false
        return source
            .filter {
                if (!removed && it == element) {
                    removed = true
                    false
                } else {
                    true
                }
            }.iterator()
    }
}

class KtoxZipWithNextSequence<T, R>(
    private val source: Sequence<T>,
    private val transform: (T, T) -> R,
) : Sequence<R> {
    override fun iterator(): Iterator<R> = KtoxZipWithNextIterator(source.iterator(), transform)
}

class KtoxZipWithNextIterator<T, R>(
    private val iterator: Iterator<T>,
    private val transform: (T, T) -> R,
) : Iterator<R> {
    // -1 before the first element is read, 0 once the elements ran out, 1 while the last read is held
    private var state = -1
    private var current: T? = null

    override fun hasNext(): Boolean {
        if (state == -1) {
            if (iterator.hasNext()) {
                current = iterator.next()
                state = 1
            } else {
                state = 0
            }
        }
        return state == 1 && iterator.hasNext()
    }

    override fun next(): R {
        if (!hasNext()) throw NoSuchElementException()
        val next = iterator.next()
        val result = transform(current as T, next)
        current = next
        return result
    }
}

class KtoxRunningFoldSequence<T, R>(
    private val source: Sequence<T>,
    private val initial: R,
    private val operation: (Int, R, T) -> R,
) : Sequence<R> {
    override fun iterator(): Iterator<R> = KtoxRunningFoldIterator(source.iterator(), initial, operation)
}

class KtoxRunningFoldIterator<T, R>(
    private val iterator: Iterator<T>,
    private var accumulator: R,
    private val operation: (Int, R, T) -> R,
) : Iterator<R> {
    private var started = false
    private var index = 0

    override fun hasNext(): Boolean = !started || iterator.hasNext()

    override fun next(): R {
        if (!started) {
            started = true
            return accumulator
        }
        accumulator = operation(index++, accumulator, iterator.next())
        return accumulator
    }
}

class KtoxRunningReduceSequence<S, T : S>(
    private val source: Sequence<T>,
    private val operation: (Int, S, T) -> S,
) : Sequence<S> {
    override fun iterator(): Iterator<S> = KtoxRunningReduceIterator(source.iterator(), operation)
}

class KtoxRunningReduceIterator<S, T : S>(
    private val iterator: Iterator<T>,
    private val operation: (Int, S, T) -> S,
) : Iterator<S> {
    private var started = false
    private var accumulator: S? = null
    private var index = 1

    override fun hasNext(): Boolean = iterator.hasNext()

    override fun next(): S {
        if (!started) {
            started = true
            val first: S = iterator.next()
            accumulator = first
            return first
        }
        val result = operation(index++, accumulator as S, iterator.next())
        accumulator = result
        return result
    }
}

/** Kotlin's windows of a sequence: [size] elements each, the next one [step] elements on, partial ones at the end. */
class KtoxWindowedSequence<T>(
    private val source: Sequence<T>,
    private val size: Int,
    private val step: Int,
    private val partialWindows: Boolean,
) : Sequence<List<T>> {
    override fun iterator(): Iterator<List<T>> = KtoxWindowedIterator(source.iterator(), size, step, partialWindows)
}

class KtoxWindowedIterator<T>(
    private val iterator: Iterator<T>,
    private val size: Int,
    private val step: Int,
    private val partialWindows: Boolean,
) : Iterator<List<T>> {
    private val buffer = ArrayList<T>()
    private var skip = 0
    private var exhausted = false
    private var pending: List<T>? = null

    private fun computeNext(): List<T>? {
        while (!exhausted) {
            if (!iterator.hasNext()) {
                exhausted = true
                break
            }
            val element = iterator.next()
            if (skip > 0) {
                skip--
                continue
            }
            buffer.add(element)
            if (buffer.size == size) {
                val window = ArrayList(buffer)
                if (step >= size) {
                    buffer.clear()
                    skip = step - size
                } else {
                    repeat(step) { buffer.removeAt(0) }
                }
                return window
            }
        }
        // The partial windows at the end: what is left, then what is left a step on, while there is some.
        if (partialWindows && buffer.isNotEmpty()) {
            val window = ArrayList(buffer)
            if (step >= buffer.size) buffer.clear() else repeat(step) { buffer.removeAt(0) }
            return window
        }
        return null
    }

    override fun hasNext(): Boolean {
        if (pending == null) pending = computeNext()
        return pending != null
    }

    override fun next(): List<T> {
        if (!hasNext()) throw NoSuchElementException()
        val window = pending as List<T>
        pending = null
        return window
    }
}

/** A text's windows, from index 0 up to [last], [step] apart: each [size] characters, or what is left of the text. */
class KtoxStringWindowIterator(
    private val text: CharSequence,
    private val size: Int,
    private val step: Int,
    private val last: Int,
) : Iterator<CharSequence> {
    private var index = 0

    override fun hasNext(): Boolean = index <= last

    override fun next(): CharSequence {
        if (!hasNext()) throw NoSuchElementException()
        val end = index + size
        val coercedEnd = if (end < 0 || end > text.length) text.length else end
        val window = text.subSequence(index, coercedEnd)
        index += step
        return window
    }
}
