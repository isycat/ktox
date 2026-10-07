/*
 * Kotlin's own collection functions, written in Kotlin.
 *
 * ktox reads this file beside the program's and binds the program's calls to what it declares: a file that names no
 * function of its own sees these before the standard library's (a star import comes before a default one). Each is what
 * the standard library's source does, in the Kotlin every target already answers - a loop, an index, an `add` - so a
 * target renders it as it renders a program's own function and learns nothing.
 *
 * What may be written here: what ktox itself transpiles to every target it is given to. A function of the standard
 * library a body calls is the target's own unless this file declares it.
 */
@file:Suppress("unused", "NOTHING_TO_INLINE", "EXTENSION_SHADOWED_BY_MEMBER", "INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")

package ktox.runtime

// ---------------------------------------------------------------------------------------------------------------------
// Into a destination
// ---------------------------------------------------------------------------------------------------------------------

fun <T, C : MutableCollection<in T>> Iterable<T>.toCollection(destination: C): C {
    for (item in this) destination.add(item)
    return destination
}

inline fun <T, C : MutableCollection<in T>> Iterable<T>.filterTo(destination: C, predicate: (T) -> Boolean): C {
    for (element in this) if (predicate(element)) destination.add(element)
    return destination
}

inline fun <T, C : MutableCollection<in T>> Iterable<T>.filterNotTo(destination: C, predicate: (T) -> Boolean): C {
    for (element in this) if (!predicate(element)) destination.add(element)
    return destination
}

fun <C : MutableCollection<in T>, T : Any> Iterable<T?>.filterNotNullTo(destination: C): C {
    for (element in this) if (element != null) destination.add(element)
    return destination
}

inline fun <T, C : MutableCollection<in T>> Iterable<T>.filterIndexedTo(destination: C, predicate: (index: Int, T) -> Boolean): C {
    var index = 0
    for (element in this) {
        if (predicate(index, element)) destination.add(element)
        index += 1
    }
    return destination
}

inline fun <T, R, C : MutableCollection<in R>> Iterable<T>.mapTo(destination: C, transform: (T) -> R): C {
    for (item in this) destination.add(transform(item))
    return destination
}

inline fun <T, R, C : MutableCollection<in R>> Iterable<T>.mapIndexedTo(destination: C, transform: (index: Int, T) -> R): C {
    var index = 0
    for (item in this) {
        destination.add(transform(index, item))
        index += 1
    }
    return destination
}

inline fun <T, R : Any, C : MutableCollection<in R>> Iterable<T>.mapNotNullTo(destination: C, transform: (T) -> R?): C {
    for (item in this) {
        val mapped = transform(item)
        if (mapped != null) destination.add(mapped)
    }
    return destination
}

inline fun <T, R : Any, C : MutableCollection<in R>> Iterable<T>.mapIndexedNotNullTo(
    destination: C,
    transform: (index: Int, T) -> R?,
): C {
    var index = 0
    for (item in this) {
        val mapped = transform(index, item)
        if (mapped != null) destination.add(mapped)
        index += 1
    }
    return destination
}

inline fun <T, R, C : MutableCollection<in R>> Iterable<T>.flatMapTo(destination: C, transform: (T) -> Iterable<R>): C {
    for (element in this) {
        for (item in transform(element)) destination.add(item)
    }
    return destination
}

inline fun <T, R, C : MutableCollection<in R>> Iterable<T>.flatMapIndexedTo(
    destination: C,
    transform: (index: Int, T) -> Iterable<R>,
): C {
    var index = 0
    for (element in this) {
        for (item in transform(index, element)) destination.add(item)
        index += 1
    }
    return destination
}

inline fun <T, K, V, M : MutableMap<in K, in V>> Iterable<T>.associateTo(destination: M, transform: (T) -> Pair<K, V>): M {
    for (element in this) {
        val pair = transform(element)
        destination.put(pair.first, pair.second)
    }
    return destination
}

inline fun <T, K, M : MutableMap<in K, in T>> Iterable<T>.associateByTo(destination: M, keySelector: (T) -> K): M {
    for (element in this) destination.put(keySelector(element), element)
    return destination
}

inline fun <T, K, V, M : MutableMap<in K, in V>> Iterable<T>.associateByTo(
    destination: M,
    keySelector: (T) -> K,
    valueTransform: (T) -> V,
): M {
    for (element in this) destination.put(keySelector(element), valueTransform(element))
    return destination
}

inline fun <K, V, M : MutableMap<in K, in V>> Iterable<K>.associateWithTo(destination: M, valueSelector: (K) -> V): M {
    for (element in this) destination.put(element, valueSelector(element))
    return destination
}

inline fun <T, K, M : MutableMap<in K, MutableList<T>>> Iterable<T>.groupByTo(destination: M, keySelector: (T) -> K): M {
    for (element in this) {
        val key = keySelector(element)
        val held = destination.get(key)
        if (held == null) {
            val list = mutableListOf<T>()
            destination.put(key, list)
            list.add(element)
        } else {
            held.add(element)
        }
    }
    return destination
}

inline fun <T, K, V, M : MutableMap<in K, MutableList<V>>> Iterable<T>.groupByTo(
    destination: M,
    keySelector: (T) -> K,
    valueTransform: (T) -> V,
): M {
    for (element in this) {
        val key = keySelector(element)
        val held = destination.get(key)
        if (held == null) {
            val list = mutableListOf<V>()
            destination.put(key, list)
            list.add(valueTransform(element))
        } else {
            held.add(valueTransform(element))
        }
    }
    return destination
}

inline fun <T, K, V> Iterable<T>.groupBy(keySelector: (T) -> K, valueTransform: (T) -> V): Map<K, List<V>> {
    val destination = LinkedHashMap<K, MutableList<V>>()
    for (element in this) {
        val key = keySelector(element)
        val held = destination.get(key)
        if (held == null) {
            val list = mutableListOf<V>()
            destination.put(key, list)
            list.add(valueTransform(element))
        } else {
            held.add(valueTransform(element))
        }
    }
    return destination
}

// ---------------------------------------------------------------------------------------------------------------------
// From the right
// ---------------------------------------------------------------------------------------------------------------------

inline fun <T, R> List<T>.foldRight(initial: R, operation: (T, acc: R) -> R): R {
    var accumulator = initial
    var index = size - 1
    while (index >= 0) {
        accumulator = operation(get(index), accumulator)
        index -= 1
    }
    return accumulator
}

inline fun <T, R> List<T>.foldRightIndexed(initial: R, operation: (index: Int, T, acc: R) -> R): R {
    var accumulator = initial
    var index = size - 1
    while (index >= 0) {
        accumulator = operation(index, get(index), accumulator)
        index -= 1
    }
    return accumulator
}

inline fun <S, T : S> List<T>.reduceRight(operation: (T, acc: S) -> S): S {
    if (isEmpty()) throw UnsupportedOperationException("Empty list can't be reduced.")
    var index = size - 1
    var accumulator: S = get(index)
    index -= 1
    while (index >= 0) {
        accumulator = operation(get(index), accumulator)
        index -= 1
    }
    return accumulator
}

inline fun <S, T : S> List<T>.reduceRightIndexed(operation: (index: Int, T, acc: S) -> S): S {
    if (isEmpty()) throw UnsupportedOperationException("Empty list can't be reduced.")
    var index = size - 1
    var accumulator: S = get(index)
    index -= 1
    while (index >= 0) {
        accumulator = operation(index, get(index), accumulator)
        index -= 1
    }
    return accumulator
}

inline fun <S, T : S> List<T>.reduceRightOrNull(operation: (T, acc: S) -> S): S? {
    if (isEmpty()) return null
    var index = size - 1
    var accumulator: S = get(index)
    index -= 1
    while (index >= 0) {
        accumulator = operation(get(index), accumulator)
        index -= 1
    }
    return accumulator
}

inline fun <S, T : S> List<T>.reduceRightIndexedOrNull(operation: (index: Int, T, acc: S) -> S): S? {
    if (isEmpty()) return null
    var index = size - 1
    var accumulator: S = get(index)
    index -= 1
    while (index >= 0) {
        accumulator = operation(index, get(index), accumulator)
        index -= 1
    }
    return accumulator
}

// ---------------------------------------------------------------------------------------------------------------------
// In a sorted list
// ---------------------------------------------------------------------------------------------------------------------

/** Kotlin's own check of a range within a list's size, which its binary searches make before they look. */
fun ktoxCheckSearchRange(size: Int, fromIndex: Int, toIndex: Int) {
    if (fromIndex > toIndex) throw IllegalArgumentException("fromIndex (" + fromIndex + ") is greater than toIndex (" + toIndex + ").")
    if (fromIndex < 0) throw IndexOutOfBoundsException("fromIndex (" + fromIndex + ") is less than zero.")
    if (toIndex > size) throw IndexOutOfBoundsException("toIndex (" + toIndex + ") is greater than size (" + size + ").")
}

fun <T : Comparable<T>> List<T?>.binarySearch(element: T?, fromIndex: Int = 0, toIndex: Int = size): Int {
    ktoxCheckSearchRange(size, fromIndex, toIndex)
    var low = fromIndex
    var high = toIndex - 1
    while (low <= high) {
        val mid = (low + high).ushr(1)
        val found = get(mid)
        val order = compareValues(found, element)
        if (order < 0) {
            low = mid + 1
        } else if (order > 0) {
            high = mid - 1
        } else {
            return mid
        }
    }
    return -(low + 1)
}

fun <T> List<T>.binarySearch(element: T, comparator: Comparator<in T>, fromIndex: Int = 0, toIndex: Int = size): Int {
    ktoxCheckSearchRange(size, fromIndex, toIndex)
    var low = fromIndex
    var high = toIndex - 1
    while (low <= high) {
        val mid = (low + high).ushr(1)
        val found = get(mid)
        val order = comparator.compare(found, element)
        if (order < 0) {
            low = mid + 1
        } else if (order > 0) {
            high = mid - 1
        } else {
            return mid
        }
    }
    return -(low + 1)
}

fun <T> List<T>.binarySearch(fromIndex: Int = 0, toIndex: Int = size, comparison: (T) -> Int): Int {
    ktoxCheckSearchRange(size, fromIndex, toIndex)
    var low = fromIndex
    var high = toIndex - 1
    while (low <= high) {
        val mid = (low + high).ushr(1)
        val found = get(mid)
        val order = comparison(found)
        if (order < 0) {
            low = mid + 1
        } else if (order > 0) {
            high = mid - 1
        } else {
            return mid
        }
    }
    return -(low + 1)
}

inline fun <T, K : Comparable<K>> List<T>.binarySearchBy(
    key: K?,
    fromIndex: Int = 0,
    toIndex: Int = size,
    crossinline selector: (T) -> K?,
): Int = binarySearch(fromIndex, toIndex) { compareValues(selector(it), key) }

// ---------------------------------------------------------------------------------------------------------------------
// Into a destination, from a map and from an array
// ---------------------------------------------------------------------------------------------------------------------

fun <T, C : MutableCollection<in T>> Array<out T>.toCollection(destination: C): C {
    for (item in this) destination.add(item)
    return destination
}

fun <T> Iterable<T>.toHashSet(): HashSet<T> = toCollection(HashSet<T>())

fun <T> Array<out T>.toHashSet(): HashSet<T> = toCollection(HashSet<T>())

inline fun <K, V, M : MutableMap<in K, in V>> Map<out K, V>.filterTo(destination: M, predicate: (Map.Entry<K, V>) -> Boolean): M {
    for (element in this) {
        if (predicate(element)) destination.put(element.key, element.value)
    }
    return destination
}

inline fun <K, V, M : MutableMap<in K, in V>> Map<out K, V>.filterNotTo(destination: M, predicate: (Map.Entry<K, V>) -> Boolean): M {
    for (element in this) {
        if (!predicate(element)) destination.put(element.key, element.value)
    }
    return destination
}

inline fun <K, V, R, C : MutableCollection<in R>> Map<out K, V>.mapTo(destination: C, transform: (Map.Entry<K, V>) -> R): C {
    for (item in this) destination.add(transform(item))
    return destination
}

inline fun <K, V, R : Any, C : MutableCollection<in R>> Map<out K, V>.mapNotNullTo(
    destination: C,
    transform: (Map.Entry<K, V>) -> R?,
): C {
    for (item in this) {
        val mapped = transform(item)
        if (mapped != null) destination.add(mapped)
    }
    return destination
}

inline fun <K, V, R, C : MutableCollection<in R>> Map<out K, V>.flatMapTo(
    destination: C,
    transform: (Map.Entry<K, V>) -> Iterable<R>,
): C {
    for (element in this) {
        for (item in transform(element)) destination.add(item)
    }
    return destination
}

inline fun <K, V, R> Map<out K, V>.flatMap(transform: (Map.Entry<K, V>) -> Iterable<R>): List<R> {
    val destination = ArrayList<R>()
    for (element in this) {
        for (item in transform(element)) destination.add(item)
    }
    return destination
}

inline fun <K, V, R, M : MutableMap<in R, in V>> Map<out K, V>.mapKeysTo(destination: M, transform: (Map.Entry<K, V>) -> R): M {
    for (element in this) destination.put(transform(element), element.value)
    return destination
}

inline fun <K, V, R, M : MutableMap<in K, in R>> Map<out K, V>.mapValuesTo(destination: M, transform: (Map.Entry<K, V>) -> R): M {
    for (element in this) destination.put(element.key, transform(element))
    return destination
}

fun <K, V> Map.Entry<K, V>.toPair(): Pair<K, V> = Pair(key, value)

// ---------------------------------------------------------------------------------------------------------------------
// The first that gives something, and the least and the greatest by a comparator
// ---------------------------------------------------------------------------------------------------------------------

inline fun <T, R : Any> Iterable<T>.firstNotNullOf(transform: (T) -> R?): R {
    for (element in this) {
        val result = transform(element)
        if (result != null) return result
    }
    throw NoSuchElementException("No element of the collection was transformed to a non-null value.")
}

inline fun <T, R : Any> Iterable<T>.firstNotNullOfOrNull(transform: (T) -> R?): R? {
    for (element in this) {
        val result = transform(element)
        if (result != null) return result
    }
    return null
}

inline fun <K, V, R : Any> Map<out K, V>.firstNotNullOf(transform: (Map.Entry<K, V>) -> R?): R {
    for (element in this) {
        val result = transform(element)
        if (result != null) return result
    }
    throw NoSuchElementException("No element of the map was transformed to a non-null value.")
}

inline fun <K, V, R : Any> Map<out K, V>.firstNotNullOfOrNull(transform: (Map.Entry<K, V>) -> R?): R? {
    for (element in this) {
        val result = transform(element)
        if (result != null) return result
    }
    return null
}

@Suppress("UNCHECKED_CAST")
inline fun <T, R> Iterable<T>.maxOfWith(comparator: Comparator<in R>, selector: (T) -> R): R {
    var seen = false
    var greatest: Any? = null
    for (element in this) {
        val value = selector(element)
        if (!seen) {
            greatest = value
            seen = true
        } else if (comparator.compare(greatest as R, value) < 0) {
            greatest = value
        }
    }
    if (!seen) throw NoSuchElementException()
    return greatest as R
}

@Suppress("UNCHECKED_CAST")
inline fun <T, R> Iterable<T>.maxOfWithOrNull(comparator: Comparator<in R>, selector: (T) -> R): R? {
    var seen = false
    var greatest: Any? = null
    for (element in this) {
        val value = selector(element)
        if (!seen) {
            greatest = value
            seen = true
        } else if (comparator.compare(greatest as R, value) < 0) {
            greatest = value
        }
    }
    if (!seen) return null
    return greatest as R
}

@Suppress("UNCHECKED_CAST")
inline fun <T, R> Iterable<T>.minOfWith(comparator: Comparator<in R>, selector: (T) -> R): R {
    var seen = false
    var least: Any? = null
    for (element in this) {
        val value = selector(element)
        if (!seen) {
            least = value
            seen = true
        } else if (comparator.compare(least as R, value) > 0) {
            least = value
        }
    }
    if (!seen) throw NoSuchElementException()
    return least as R
}

@Suppress("UNCHECKED_CAST")
inline fun <T, R> Iterable<T>.minOfWithOrNull(comparator: Comparator<in R>, selector: (T) -> R): R? {
    var seen = false
    var least: Any? = null
    for (element in this) {
        val value = selector(element)
        if (!seen) {
            least = value
            seen = true
        } else if (comparator.compare(least as R, value) > 0) {
            least = value
        }
    }
    if (!seen) return null
    return least as R
}

@Suppress("UNCHECKED_CAST")
fun <T : Any> Iterable<T?>.requireNoNulls(): Iterable<T> {
    for (element in this) {
        if (element == null) throw IllegalArgumentException("null element found in " + this + ".")
    }
    return this as Iterable<T>
}

@Suppress("UNCHECKED_CAST")
fun <T : Any> List<T?>.requireNoNulls(): List<T> {
    for (element in this) {
        if (element == null) throw IllegalArgumentException("null element found in " + this + ".")
    }
    return this as List<T>
}

// ---------------------------------------------------------------------------------------------------------------------
// The parts of a list, by position
// ---------------------------------------------------------------------------------------------------------------------

inline operator fun <T> List<T>.component1(): T = get(0)

inline operator fun <T> List<T>.component2(): T = get(1)

inline operator fun <T> List<T>.component3(): T = get(2)

inline operator fun <T> List<T>.component4(): T = get(3)

inline operator fun <T> List<T>.component5(): T = get(4)


// ---------------------------------------------------------------------------------------------------------------------
// Pairs into a map
// ---------------------------------------------------------------------------------------------------------------------

fun <K, V> MutableMap<in K, in V>.putAll(pairs: Iterable<Pair<K, V>>) {
    for (pair in pairs) put(pair.first, pair.second)
}

fun <K, V> MutableMap<in K, in V>.putAll(pairs: Array<out Pair<K, V>>) {
    for (pair in pairs) put(pair.first, pair.second)
}

fun <K, V> MutableMap<in K, in V>.putAll(pairs: Sequence<Pair<K, V>>) {
    for (pair in pairs) put(pair.first, pair.second)
}

fun <K, V, M : MutableMap<in K, in V>> Iterable<Pair<K, V>>.toMap(destination: M): M {
    for (pair in this) destination.put(pair.first, pair.second)
    return destination
}

fun <K, V, M : MutableMap<in K, in V>> Array<out Pair<K, V>>.toMap(destination: M): M {
    for (pair in this) destination.put(pair.first, pair.second)
    return destination
}

fun <K, V, M : MutableMap<in K, in V>> Sequence<Pair<K, V>>.toMap(destination: M): M {
    for (pair in this) destination.put(pair.first, pair.second)
    return destination
}

fun <K, V, M : MutableMap<in K, in V>> Map<out K, V>.toMap(destination: M): M {
    for (element in this) destination.put(element.key, element.value)
    return destination
}

// ---------------------------------------------------------------------------------------------------------------------
// Comparators that place null
// ---------------------------------------------------------------------------------------------------------------------

fun <T : Any> nullsFirst(comparator: Comparator<in T>): Comparator<T?> =
    Comparator { a, b ->
        if (a == null) {
            if (b == null) 0 else -1
        } else if (b == null) {
            1
        } else {
            comparator.compare(a, b)
        }
    }

fun <T : Comparable<T>> nullsFirst(): Comparator<T?> =
    Comparator { a, b ->
        if (a == null) {
            if (b == null) 0 else -1
        } else if (b == null) {
            1
        } else {
            compareValues(a, b)
        }
    }

fun <T : Any> nullsLast(comparator: Comparator<in T>): Comparator<T?> =
    Comparator { a, b ->
        if (a == null) {
            if (b == null) 0 else 1
        } else if (b == null) {
            -1
        } else {
            comparator.compare(a, b)
        }
    }

fun <T : Comparable<T>> nullsLast(): Comparator<T?> =
    Comparator { a, b ->
        if (a == null) {
            if (b == null) 0 else 1
        } else if (b == null) {
            -1
        } else {
            compareValues(a, b)
        }
    }

// ---------------------------------------------------------------------------------------------------------------------
// A map, answered as the map it is
// ---------------------------------------------------------------------------------------------------------------------

inline fun <K, V, M : Map<out K, V>> M.onEach(action: (Map.Entry<K, V>) -> Unit): M {
    for (element in this) action(element)
    return this
}

inline fun <K, V, M : Map<out K, V>> M.onEachIndexed(action: (index: Int, Map.Entry<K, V>) -> Unit): M {
    var index = 0
    for (element in this) action(index++, element)
    return this
}

inline fun <K, V> Map<K, V>.ifEmpty(defaultValue: () -> Map<K, V>): Map<K, V> = if (isEmpty()) defaultValue() else this

fun <K, V> Map<K, V>?.orEmpty(): Map<K, V> = this ?: emptyMap()

// ---------------------------------------------------------------------------------------------------------------------
// Joined into what is appended to
// ---------------------------------------------------------------------------------------------------------------------

fun <T, A : Appendable> Iterable<T>.joinTo(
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
        count++
        if (count > 1) buffer.append(separator)
        if (limit >= 0 && count > limit) break
        if (transform != null) buffer.append(transform(element)) else buffer.append(element.toString())
    }
    if (limit >= 0 && count > limit) buffer.append(truncated)
    buffer.append(postfix)
    return buffer
}
// ---------------------------------------------------------------------------------------------------------------------
// Arrays. Each function is written for Array<T> and for every primitive array, as Kotlin's own source writes them.
// ---------------------------------------------------------------------------------------------------------------------

fun <T> Array<T>.reversedArray(): Array<T> {
    val result = copyOf()
    val last = size - 1
    var index = 0
    while (index <= last) {
        result[index] = get(last - index)
        index += 1
    }
    return result
}

fun IntArray.reversedArray(): IntArray {
    val result = copyOf()
    val last = size - 1
    var index = 0
    while (index <= last) {
        result[index] = get(last - index)
        index += 1
    }
    return result
}

fun LongArray.reversedArray(): LongArray {
    val result = copyOf()
    val last = size - 1
    var index = 0
    while (index <= last) {
        result[index] = get(last - index)
        index += 1
    }
    return result
}

fun ShortArray.reversedArray(): ShortArray {
    val result = copyOf()
    val last = size - 1
    var index = 0
    while (index <= last) {
        result[index] = get(last - index)
        index += 1
    }
    return result
}

fun ByteArray.reversedArray(): ByteArray {
    val result = copyOf()
    val last = size - 1
    var index = 0
    while (index <= last) {
        result[index] = get(last - index)
        index += 1
    }
    return result
}

fun FloatArray.reversedArray(): FloatArray {
    val result = copyOf()
    val last = size - 1
    var index = 0
    while (index <= last) {
        result[index] = get(last - index)
        index += 1
    }
    return result
}

fun DoubleArray.reversedArray(): DoubleArray {
    val result = copyOf()
    val last = size - 1
    var index = 0
    while (index <= last) {
        result[index] = get(last - index)
        index += 1
    }
    return result
}

fun BooleanArray.reversedArray(): BooleanArray {
    val result = copyOf()
    val last = size - 1
    var index = 0
    while (index <= last) {
        result[index] = get(last - index)
        index += 1
    }
    return result
}

fun CharArray.reversedArray(): CharArray {
    val result = copyOf()
    val last = size - 1
    var index = 0
    while (index <= last) {
        result[index] = get(last - index)
        index += 1
    }
    return result
}

fun <T> Array<T>.sliceArray(indices: IntRange): Array<T> {
    if (indices.isEmpty()) return copyOfRange(0, 0)
    return copyOfRange(indices.start, indices.endInclusive + 1)
}

@Suppress("UNCHECKED_CAST")
fun <T> Array<T>.sliceArray(indices: Collection<Int>): Array<T> {
    val result = copyOf(indices.size)
    var target = 0
    for (index in indices) {
        result[target] = get(index)
        target += 1
    }
    return result as Array<T>
}

fun IntArray.sliceArray(indices: IntRange): IntArray {
    if (indices.isEmpty()) return IntArray(0)
    return copyOfRange(indices.start, indices.endInclusive + 1)
}

fun IntArray.sliceArray(indices: Collection<Int>): IntArray {
    val result = IntArray(indices.size)
    var target = 0
    for (index in indices) {
        result[target] = get(index)
        target += 1
    }
    return result
}

fun LongArray.sliceArray(indices: IntRange): LongArray {
    if (indices.isEmpty()) return LongArray(0)
    return copyOfRange(indices.start, indices.endInclusive + 1)
}

fun LongArray.sliceArray(indices: Collection<Int>): LongArray {
    val result = LongArray(indices.size)
    var target = 0
    for (index in indices) {
        result[target] = get(index)
        target += 1
    }
    return result
}

fun ShortArray.sliceArray(indices: IntRange): ShortArray {
    if (indices.isEmpty()) return ShortArray(0)
    return copyOfRange(indices.start, indices.endInclusive + 1)
}

fun ShortArray.sliceArray(indices: Collection<Int>): ShortArray {
    val result = ShortArray(indices.size)
    var target = 0
    for (index in indices) {
        result[target] = get(index)
        target += 1
    }
    return result
}

fun ByteArray.sliceArray(indices: IntRange): ByteArray {
    if (indices.isEmpty()) return ByteArray(0)
    return copyOfRange(indices.start, indices.endInclusive + 1)
}

fun ByteArray.sliceArray(indices: Collection<Int>): ByteArray {
    val result = ByteArray(indices.size)
    var target = 0
    for (index in indices) {
        result[target] = get(index)
        target += 1
    }
    return result
}

fun FloatArray.sliceArray(indices: IntRange): FloatArray {
    if (indices.isEmpty()) return FloatArray(0)
    return copyOfRange(indices.start, indices.endInclusive + 1)
}

fun FloatArray.sliceArray(indices: Collection<Int>): FloatArray {
    val result = FloatArray(indices.size)
    var target = 0
    for (index in indices) {
        result[target] = get(index)
        target += 1
    }
    return result
}

fun DoubleArray.sliceArray(indices: IntRange): DoubleArray {
    if (indices.isEmpty()) return DoubleArray(0)
    return copyOfRange(indices.start, indices.endInclusive + 1)
}

fun DoubleArray.sliceArray(indices: Collection<Int>): DoubleArray {
    val result = DoubleArray(indices.size)
    var target = 0
    for (index in indices) {
        result[target] = get(index)
        target += 1
    }
    return result
}

fun BooleanArray.sliceArray(indices: IntRange): BooleanArray {
    if (indices.isEmpty()) return BooleanArray(0)
    return copyOfRange(indices.start, indices.endInclusive + 1)
}

fun BooleanArray.sliceArray(indices: Collection<Int>): BooleanArray {
    val result = BooleanArray(indices.size)
    var target = 0
    for (index in indices) {
        result[target] = get(index)
        target += 1
    }
    return result
}

fun CharArray.sliceArray(indices: IntRange): CharArray {
    if (indices.isEmpty()) return CharArray(0)
    return copyOfRange(indices.start, indices.endInclusive + 1)
}

fun CharArray.sliceArray(indices: Collection<Int>): CharArray {
    val result = CharArray(indices.size)
    var target = 0
    for (index in indices) {
        result[target] = get(index)
        target += 1
    }
    return result
}

fun <T> Array<out T>.sortedArrayWith(comparator: Comparator<in T>): Array<out T> {
    if (isEmpty()) return this
    val result = copyOf()
    result.sortWith(comparator)
    return result
}

fun <T> Array<out T>.copyInto(destination: Array<T>, destinationOffset: Int = 0, startIndex: Int = 0, endIndex: Int = size): Array<T> {
    val count = endIndex - startIndex
    if (startIndex < 0 || endIndex > size || count < 0 || destinationOffset < 0 || destinationOffset + count > destination.size) {
        throw IndexOutOfBoundsException(
            "startIndex: " + startIndex + ", endIndex: " + endIndex + ", size: " + size + ", destinationOffset: " + destinationOffset +
                ", destination size: " + destination.size,
        )
    }
    if (destinationOffset <= startIndex) {
        var index = 0
        while (index < count) {
            destination[destinationOffset + index] = get(startIndex + index)
            index += 1
        }
    } else {
        var index = count - 1
        while (index >= 0) {
            destination[destinationOffset + index] = get(startIndex + index)
            index -= 1
        }
    }
    return destination
}

fun IntArray.copyInto(destination: IntArray, destinationOffset: Int = 0, startIndex: Int = 0, endIndex: Int = size): IntArray {
    val count = endIndex - startIndex
    if (startIndex < 0 || endIndex > size || count < 0 || destinationOffset < 0 || destinationOffset + count > destination.size) {
        throw IndexOutOfBoundsException(
            "startIndex: " + startIndex + ", endIndex: " + endIndex + ", size: " + size + ", destinationOffset: " + destinationOffset +
                ", destination size: " + destination.size,
        )
    }
    if (destinationOffset <= startIndex) {
        var index = 0
        while (index < count) {
            destination[destinationOffset + index] = get(startIndex + index)
            index += 1
        }
    } else {
        var index = count - 1
        while (index >= 0) {
            destination[destinationOffset + index] = get(startIndex + index)
            index -= 1
        }
    }
    return destination
}

fun LongArray.copyInto(destination: LongArray, destinationOffset: Int = 0, startIndex: Int = 0, endIndex: Int = size): LongArray {
    val count = endIndex - startIndex
    if (startIndex < 0 || endIndex > size || count < 0 || destinationOffset < 0 || destinationOffset + count > destination.size) {
        throw IndexOutOfBoundsException(
            "startIndex: " + startIndex + ", endIndex: " + endIndex + ", size: " + size + ", destinationOffset: " + destinationOffset +
                ", destination size: " + destination.size,
        )
    }
    if (destinationOffset <= startIndex) {
        var index = 0
        while (index < count) {
            destination[destinationOffset + index] = get(startIndex + index)
            index += 1
        }
    } else {
        var index = count - 1
        while (index >= 0) {
            destination[destinationOffset + index] = get(startIndex + index)
            index -= 1
        }
    }
    return destination
}

fun ShortArray.copyInto(destination: ShortArray, destinationOffset: Int = 0, startIndex: Int = 0, endIndex: Int = size): ShortArray {
    val count = endIndex - startIndex
    if (startIndex < 0 || endIndex > size || count < 0 || destinationOffset < 0 || destinationOffset + count > destination.size) {
        throw IndexOutOfBoundsException(
            "startIndex: " + startIndex + ", endIndex: " + endIndex + ", size: " + size + ", destinationOffset: " + destinationOffset +
                ", destination size: " + destination.size,
        )
    }
    if (destinationOffset <= startIndex) {
        var index = 0
        while (index < count) {
            destination[destinationOffset + index] = get(startIndex + index)
            index += 1
        }
    } else {
        var index = count - 1
        while (index >= 0) {
            destination[destinationOffset + index] = get(startIndex + index)
            index -= 1
        }
    }
    return destination
}

fun ByteArray.copyInto(destination: ByteArray, destinationOffset: Int = 0, startIndex: Int = 0, endIndex: Int = size): ByteArray {
    val count = endIndex - startIndex
    if (startIndex < 0 || endIndex > size || count < 0 || destinationOffset < 0 || destinationOffset + count > destination.size) {
        throw IndexOutOfBoundsException(
            "startIndex: " + startIndex + ", endIndex: " + endIndex + ", size: " + size + ", destinationOffset: " + destinationOffset +
                ", destination size: " + destination.size,
        )
    }
    if (destinationOffset <= startIndex) {
        var index = 0
        while (index < count) {
            destination[destinationOffset + index] = get(startIndex + index)
            index += 1
        }
    } else {
        var index = count - 1
        while (index >= 0) {
            destination[destinationOffset + index] = get(startIndex + index)
            index -= 1
        }
    }
    return destination
}

fun FloatArray.copyInto(destination: FloatArray, destinationOffset: Int = 0, startIndex: Int = 0, endIndex: Int = size): FloatArray {
    val count = endIndex - startIndex
    if (startIndex < 0 || endIndex > size || count < 0 || destinationOffset < 0 || destinationOffset + count > destination.size) {
        throw IndexOutOfBoundsException(
            "startIndex: " + startIndex + ", endIndex: " + endIndex + ", size: " + size + ", destinationOffset: " + destinationOffset +
                ", destination size: " + destination.size,
        )
    }
    if (destinationOffset <= startIndex) {
        var index = 0
        while (index < count) {
            destination[destinationOffset + index] = get(startIndex + index)
            index += 1
        }
    } else {
        var index = count - 1
        while (index >= 0) {
            destination[destinationOffset + index] = get(startIndex + index)
            index -= 1
        }
    }
    return destination
}

fun DoubleArray.copyInto(destination: DoubleArray, destinationOffset: Int = 0, startIndex: Int = 0, endIndex: Int = size): DoubleArray {
    val count = endIndex - startIndex
    if (startIndex < 0 || endIndex > size || count < 0 || destinationOffset < 0 || destinationOffset + count > destination.size) {
        throw IndexOutOfBoundsException(
            "startIndex: " + startIndex + ", endIndex: " + endIndex + ", size: " + size + ", destinationOffset: " + destinationOffset +
                ", destination size: " + destination.size,
        )
    }
    if (destinationOffset <= startIndex) {
        var index = 0
        while (index < count) {
            destination[destinationOffset + index] = get(startIndex + index)
            index += 1
        }
    } else {
        var index = count - 1
        while (index >= 0) {
            destination[destinationOffset + index] = get(startIndex + index)
            index -= 1
        }
    }
    return destination
}

fun BooleanArray.copyInto(destination: BooleanArray, destinationOffset: Int = 0, startIndex: Int = 0, endIndex: Int = size): BooleanArray {
    val count = endIndex - startIndex
    if (startIndex < 0 || endIndex > size || count < 0 || destinationOffset < 0 || destinationOffset + count > destination.size) {
        throw IndexOutOfBoundsException(
            "startIndex: " + startIndex + ", endIndex: " + endIndex + ", size: " + size + ", destinationOffset: " + destinationOffset +
                ", destination size: " + destination.size,
        )
    }
    if (destinationOffset <= startIndex) {
        var index = 0
        while (index < count) {
            destination[destinationOffset + index] = get(startIndex + index)
            index += 1
        }
    } else {
        var index = count - 1
        while (index >= 0) {
            destination[destinationOffset + index] = get(startIndex + index)
            index -= 1
        }
    }
    return destination
}

fun CharArray.copyInto(destination: CharArray, destinationOffset: Int = 0, startIndex: Int = 0, endIndex: Int = size): CharArray {
    val count = endIndex - startIndex
    if (startIndex < 0 || endIndex > size || count < 0 || destinationOffset < 0 || destinationOffset + count > destination.size) {
        throw IndexOutOfBoundsException(
            "startIndex: " + startIndex + ", endIndex: " + endIndex + ", size: " + size + ", destinationOffset: " + destinationOffset +
                ", destination size: " + destination.size,
        )
    }
    if (destinationOffset <= startIndex) {
        var index = 0
        while (index < count) {
            destination[destinationOffset + index] = get(startIndex + index)
            index += 1
        }
    } else {
        var index = count - 1
        while (index >= 0) {
            destination[destinationOffset + index] = get(startIndex + index)
            index -= 1
        }
    }
    return destination
}

infix fun <T> Array<out T>?.contentEquals(other: Array<out T>?): Boolean {
    if (this === other) return true
    if (this == null || other == null) return false
    if (size != other.size) return false
    var index = 0
    while (index < size) {
        if (get(index) != other.get(index)) return false
        index += 1
    }
    return true
}

fun <T> Array<out T>?.contentHashCode(): Int {
    if (this == null) return 0
    var result = 1
    for (element in this) result = 31 * result + (element?.hashCode() ?: 0)
    return result
}

fun <T> Array<out T>?.contentToString(): String {
    if (this == null) return "null"
    return joinToString(", ", "[", "]")
}

infix fun IntArray?.contentEquals(other: IntArray?): Boolean {
    if (this === other) return true
    if (this == null || other == null) return false
    if (size != other.size) return false
    var index = 0
    while (index < size) {
        if (get(index) != other.get(index)) return false
        index += 1
    }
    return true
}

fun IntArray?.contentHashCode(): Int {
    if (this == null) return 0
    var result = 1
    for (element in this) result = 31 * result + element.hashCode()
    return result
}

fun IntArray?.contentToString(): String {
    if (this == null) return "null"
    return joinToString(", ", "[", "]")
}

infix fun LongArray?.contentEquals(other: LongArray?): Boolean {
    if (this === other) return true
    if (this == null || other == null) return false
    if (size != other.size) return false
    var index = 0
    while (index < size) {
        if (get(index) != other.get(index)) return false
        index += 1
    }
    return true
}

fun LongArray?.contentHashCode(): Int {
    if (this == null) return 0
    var result = 1
    for (element in this) result = 31 * result + element.hashCode()
    return result
}

fun LongArray?.contentToString(): String {
    if (this == null) return "null"
    return joinToString(", ", "[", "]")
}

infix fun ShortArray?.contentEquals(other: ShortArray?): Boolean {
    if (this === other) return true
    if (this == null || other == null) return false
    if (size != other.size) return false
    var index = 0
    while (index < size) {
        if (get(index) != other.get(index)) return false
        index += 1
    }
    return true
}

fun ShortArray?.contentHashCode(): Int {
    if (this == null) return 0
    var result = 1
    for (element in this) result = 31 * result + element.hashCode()
    return result
}

fun ShortArray?.contentToString(): String {
    if (this == null) return "null"
    return joinToString(", ", "[", "]")
}

infix fun ByteArray?.contentEquals(other: ByteArray?): Boolean {
    if (this === other) return true
    if (this == null || other == null) return false
    if (size != other.size) return false
    var index = 0
    while (index < size) {
        if (get(index) != other.get(index)) return false
        index += 1
    }
    return true
}

fun ByteArray?.contentHashCode(): Int {
    if (this == null) return 0
    var result = 1
    for (element in this) result = 31 * result + element.hashCode()
    return result
}

fun ByteArray?.contentToString(): String {
    if (this == null) return "null"
    return joinToString(", ", "[", "]")
}

infix fun FloatArray?.contentEquals(other: FloatArray?): Boolean {
    if (this === other) return true
    if (this == null || other == null) return false
    if (size != other.size) return false
    var index = 0
    while (index < size) {
        if (get(index) != other.get(index)) return false
        index += 1
    }
    return true
}

fun FloatArray?.contentHashCode(): Int {
    if (this == null) return 0
    var result = 1
    for (element in this) result = 31 * result + element.hashCode()
    return result
}

fun FloatArray?.contentToString(): String {
    if (this == null) return "null"
    return joinToString(", ", "[", "]")
}

infix fun DoubleArray?.contentEquals(other: DoubleArray?): Boolean {
    if (this === other) return true
    if (this == null || other == null) return false
    if (size != other.size) return false
    var index = 0
    while (index < size) {
        if (get(index) != other.get(index)) return false
        index += 1
    }
    return true
}

fun DoubleArray?.contentHashCode(): Int {
    if (this == null) return 0
    var result = 1
    for (element in this) result = 31 * result + element.hashCode()
    return result
}

fun DoubleArray?.contentToString(): String {
    if (this == null) return "null"
    return joinToString(", ", "[", "]")
}

infix fun BooleanArray?.contentEquals(other: BooleanArray?): Boolean {
    if (this === other) return true
    if (this == null || other == null) return false
    if (size != other.size) return false
    var index = 0
    while (index < size) {
        if (get(index) != other.get(index)) return false
        index += 1
    }
    return true
}

fun BooleanArray?.contentHashCode(): Int {
    if (this == null) return 0
    var result = 1
    for (element in this) result = 31 * result + element.hashCode()
    return result
}

fun BooleanArray?.contentToString(): String {
    if (this == null) return "null"
    return joinToString(", ", "[", "]")
}

infix fun CharArray?.contentEquals(other: CharArray?): Boolean {
    if (this === other) return true
    if (this == null || other == null) return false
    if (size != other.size) return false
    var index = 0
    while (index < size) {
        if (get(index) != other.get(index)) return false
        index += 1
    }
    return true
}

fun CharArray?.contentHashCode(): Int {
    if (this == null) return 0
    var result = 1
    for (element in this) result = 31 * result + element.hashCode()
    return result
}

fun CharArray?.contentToString(): String {
    if (this == null) return "null"
    return joinToString(", ", "[", "]")
}

infix fun <T> Array<out T>?.contentDeepEquals(other: Array<out T>?): Boolean {
    if (this === other) return true
    if (this == null || other == null) return false
    if (size != other.size) return false
    var index = 0
    while (index < size) {
        val mine = get(index)
        val theirs = other.get(index)
        if (mine == null || theirs == null) {
            if (mine != null || theirs != null) return false
        } else if (mine is Array<*> && theirs is Array<*>) {
            if (!mine.contentDeepEquals(theirs)) return false
        } else if (mine != theirs) {
            return false
        }
        index += 1
    }
    return true
}

fun <T> Array<out T>?.contentDeepHashCode(): Int {
    if (this == null) return 0
    var result = 1
    for (element in this) {
        val hash =
            if (element == null) {
                0
            } else if (element is Array<*>) {
                element.contentDeepHashCode()
            } else {
                element.hashCode()
            }
        result = 31 * result + hash
    }
    return result
}

fun <T> Array<out T>?.contentDeepToString(): String {
    if (this == null) return "null"
    val text = StringBuilder("[")
    var index = 0
    while (index < size) {
        if (index > 0) text.append(", ")
        val element = get(index)
        if (element is Array<*>) text.append(element.contentDeepToString()) else text.append(element.toString())
        index += 1
    }
    return text.append("]").toString()
}

// ---------------------------------------------------------------------------------------------------------------------
// Refusing, choosing by a selector, and walking with an action
// ---------------------------------------------------------------------------------------------------------------------

inline fun <T> Iterable<T>.filterNot(predicate: (T) -> Boolean): List<T> {
    val result = mutableListOf<T>()
    for (item in this) if (!predicate(item)) result.add(item)
    return result
}

inline fun <K, V> Map<out K, V>.filterNot(predicate: (Map.Entry<K, V>) -> Boolean): Map<K, V> {
    val result = mutableMapOf<K, V>()
    for (entry in this) if (!predicate(entry)) result.put(entry.key, entry.value)
    return result
}

inline fun String.filterNot(predicate: (Char) -> Boolean): String {
    val result = StringBuilder()
    for (c in this) if (!predicate(c)) result.append(c)
    return result.toString()
}

inline fun <T, R : Comparable<R>> Iterable<T>.maxBy(selector: (T) -> R): T {
    val iterator = iterator()
    if (!iterator.hasNext()) throw NoSuchElementException()
    var best = iterator.next()
    var bestValue = selector(best)
    while (iterator.hasNext()) {
        val item = iterator.next()
        val value = selector(item)
        if (compareValues(bestValue, value) < 0) {
            best = item
            bestValue = value
        }
    }
    return best
}

inline fun <T, R : Comparable<R>> Iterable<T>.minBy(selector: (T) -> R): T {
    val iterator = iterator()
    if (!iterator.hasNext()) throw NoSuchElementException()
    var best = iterator.next()
    var bestValue = selector(best)
    while (iterator.hasNext()) {
        val item = iterator.next()
        val value = selector(item)
        if (compareValues(bestValue, value) > 0) {
            best = item
            bestValue = value
        }
    }
    return best
}

inline fun <K, V, R : Comparable<R>> Map<out K, V>.maxBy(selector: (Map.Entry<K, V>) -> R): Map.Entry<K, V> = entries.maxBy(selector)

inline fun <K, V, R : Comparable<R>> Map<out K, V>.minBy(selector: (Map.Entry<K, V>) -> R): Map.Entry<K, V> = entries.minBy(selector)

inline fun <T, C : Iterable<T>> C.onEach(action: (T) -> Unit): C {
    for (item in this) action(item)
    return this
}

inline fun <T, C : Iterable<T>> C.onEachIndexed(action: (index: Int, T) -> Unit): C {
    var index = 0
    for (item in this) {
        action(index, item)
        index += 1
    }
    return this
}

// ---------------------------------------------------------------------------------------------------------------------
// Reducing and running
// ---------------------------------------------------------------------------------------------------------------------

inline fun <S, T : S> Iterable<T>.reduceOrNull(operation: (acc: S, T) -> S): S? {
    val iterator = iterator()
    if (!iterator.hasNext()) return null
    var accumulator: S = iterator.next()
    while (iterator.hasNext()) accumulator = operation(accumulator, iterator.next())
    return accumulator
}

inline fun <S, T : S> Iterable<T>.reduceIndexedOrNull(operation: (index: Int, acc: S, T) -> S): S? {
    val iterator = iterator()
    if (!iterator.hasNext()) return null
    var index = 1
    var accumulator: S = iterator.next()
    while (iterator.hasNext()) {
        accumulator = operation(index, accumulator, iterator.next())
        index += 1
    }
    return accumulator
}

inline fun <T, R> Iterable<T>.runningFoldIndexed(initial: R, operation: (index: Int, acc: R, T) -> R): List<R> {
    val result = mutableListOf(initial)
    var accumulator = initial
    var index = 0
    for (item in this) {
        accumulator = operation(index, accumulator, item)
        result.add(accumulator)
        index += 1
    }
    return result
}

inline fun <T, R> Iterable<T>.scanIndexed(initial: R, operation: (index: Int, acc: R, T) -> R): List<R> =
    runningFoldIndexed(initial, operation)

inline fun <S, T : S> Iterable<T>.runningReduceIndexed(operation: (index: Int, acc: S, T) -> S): List<S> {
    val iterator = iterator()
    if (!iterator.hasNext()) return listOf()
    var accumulator: S = iterator.next()
    val result = mutableListOf(accumulator)
    var index = 1
    while (iterator.hasNext()) {
        accumulator = operation(index, accumulator, iterator.next())
        result.add(accumulator)
        index += 1
    }
    return result
}

// ---------------------------------------------------------------------------------------------------------------------
// From the end, and by index
// ---------------------------------------------------------------------------------------------------------------------

fun <T> List<T>.dropLast(n: Int): List<T> {
    if (n < 0) throw IllegalArgumentException("Requested element count " + n + " is less than zero.")
    val kept = size - n
    return take(if (kept < 0) 0 else kept)
}

fun String.dropLast(n: Int): String {
    if (n < 0) throw IllegalArgumentException("Requested character count " + n + " is less than zero.")
    val kept = length - n
    return take(if (kept < 0) 0 else kept)
}

inline fun <T> List<T>.dropLastWhile(predicate: (T) -> Boolean): List<T> {
    var index = size - 1
    while (index >= 0) {
        if (!predicate(get(index))) return take(index + 1)
        index -= 1
    }
    return listOf()
}

inline fun String.dropLastWhile(predicate: (Char) -> Boolean): String {
    var index = length - 1
    while (index >= 0) {
        if (!predicate(this[index])) return substring(0, index + 1)
        index -= 1
    }
    return ""
}

inline fun <T> List<T>.takeLastWhile(predicate: (T) -> Boolean): List<T> {
    var index = size - 1
    while (index >= 0) {
        if (!predicate(get(index))) return drop(index + 1)
        index -= 1
    }
    return toList()
}

inline fun String.takeLastWhile(predicate: (Char) -> Boolean): String {
    var index = length - 1
    while (index >= 0) {
        if (!predicate(this[index])) return substring(index + 1)
        index -= 1
    }
    return this
}

fun <T> List<T>.slice(indices: IntRange): List<T> {
    if (indices.isEmpty()) return listOf()
    return subList(indices.first, indices.last + 1).toList()
}

fun <T> List<T>.slice(indices: Iterable<Int>): List<T> {
    val result = mutableListOf<T>()
    for (index in indices) result.add(get(index))
    return result
}

fun String.slice(indices: IntRange): String {
    if (indices.isEmpty()) return ""
    return substring(indices.first, indices.last + 1)
}

fun CharArray.concatToString(): String {
    val result = StringBuilder()
    for (c in this) result.append(c)
    return result.toString()
}

fun CharArray.concatToString(startIndex: Int = 0, endIndex: Int = this.size): String {
    if (startIndex < 0 || endIndex > size || startIndex > endIndex) {
        throw IndexOutOfBoundsException("startIndex: " + startIndex + ", endIndex: " + endIndex + ", size: " + size)
    }
    val result = StringBuilder()
    var index = startIndex
    while (index < endIndex) {
        result.append(this[index])
        index += 1
    }
    return result.toString()
}

fun <K, V> Map<out K, V>.toMutableMap(): MutableMap<K, V> {
    val result = mutableMapOf<K, V>()
    for (entry in this) result.put(entry.key, entry.value)
    return result
}

// ---------------------------------------------------------------------------------------------------------------------
// Finding, and the array and String faces of what lists have above
// ---------------------------------------------------------------------------------------------------------------------

inline fun <T> Iterable<T>.find(predicate: (T) -> Boolean): T? {
    for (item in this) if (predicate(item)) return item
    return null
}

inline fun <T> Iterable<T>.findLast(predicate: (T) -> Boolean): T? {
    var last: T? = null
    for (item in this) if (predicate(item)) last = item
    return last
}

inline fun <R> CharSequence.foldRightIndexed(initial: R, operation: (index: Int, Char, acc: R) -> R): R {
    var accumulator = initial
    var index = length - 1
    while (index >= 0) {
        accumulator = operation(index, this[index], accumulator)
        index -= 1
    }
    return accumulator
}

fun <T> Array<out T>.slice(indices: IntRange): List<T> {
    if (indices.isEmpty()) return listOf()
    val result = mutableListOf<T>()
    for (index in indices) result.add(this[index])
    return result
}

fun IntArray.slice(indices: IntRange): List<Int> {
    if (indices.isEmpty()) return listOf()
    val result = mutableListOf<Int>()
    for (index in indices) result.add(this[index])
    return result
}

inline fun <S, T : S> Array<out T>.reduceRightOrNull(operation: (T, acc: S) -> S): S? {
    if (isEmpty()) return null
    var index = size - 1
    var accumulator: S = this[index]
    index -= 1
    while (index >= 0) {
        accumulator = operation(this[index], accumulator)
        index -= 1
    }
    return accumulator
}

inline fun <S, T : S> Array<out T>.reduceRightIndexed(operation: (index: Int, T, acc: S) -> S): S {
    if (isEmpty()) throw UnsupportedOperationException("Empty array can't be reduced.")
    var index = size - 1
    var accumulator: S = this[index]
    index -= 1
    while (index >= 0) {
        accumulator = operation(index, this[index], accumulator)
        index -= 1
    }
    return accumulator
}

inline fun <S, T : S> Array<out T>.reduceRightIndexedOrNull(operation: (index: Int, T, acc: S) -> S): S? {
    if (isEmpty()) return null
    var index = size - 1
    var accumulator: S = this[index]
    index -= 1
    while (index >= 0) {
        accumulator = operation(index, this[index], accumulator)
        index -= 1
    }
    return accumulator
}

inline fun <T, R> Array<out T>.foldRightIndexed(initial: R, operation: (index: Int, T, acc: R) -> R): R {
    var index = size - 1
    var accumulator = initial
    while (index >= 0) {
        accumulator = operation(index, this[index], accumulator)
        index -= 1
    }
    return accumulator
}

// ---------------------------------------------------------------------------------------------------------------------
// Strings: the overloads a target's own string helpers may not have - a Char where a String was, a start index,
// ignoreCase - and the parsing, indenting and range edits, each as the standard library's source answers it.
// ---------------------------------------------------------------------------------------------------------------------

/** Whether [other] stands in [text] at [offset], character by character, case-insensitively where [ignoreCase] says. */
fun ktoxRegionMatches(text: String, offset: Int, other: String, ignoreCase: Boolean): Boolean {
    if (offset < 0 || offset + other.length > text.length) return false
    var index = 0
    while (index < other.length) {
        if (!ktoxCharEquals(text[offset + index], other[index], ignoreCase)) return false
        index += 1
    }
    return true
}

/** Kotlin's Char.equals(other, ignoreCase): the same character, or the same in either case. */
fun ktoxCharEquals(a: Char, b: Char, ignoreCase: Boolean): Boolean {
    if (a == b) return true
    if (!ignoreCase) return false
    return a.uppercaseChar() == b.uppercaseChar() || a.lowercaseChar() == b.lowercaseChar()
}

fun String.startsWith(prefix: String, startIndex: Int, ignoreCase: Boolean = false): Boolean =
    ktoxRegionMatches(this, startIndex, prefix, ignoreCase)

fun CharSequence.startsWith(char: Char, ignoreCase: Boolean = false): Boolean =
    length > 0 && ktoxCharEquals(this[0], char, ignoreCase)

fun CharSequence.endsWith(char: Char, ignoreCase: Boolean = false): Boolean =
    length > 0 && ktoxCharEquals(this[length - 1], char, ignoreCase)

// Where case matters Kotlin answers a String's search through Java's String.indexOf and lastIndexOf, which start a
// start past the end at the end and a last search no later than where the string fits; its own search, which
// ignoreCase takes, starts no later than the last index and finds nothing from past the end.
fun String.indexOf(string: String, startIndex: Int = 0, ignoreCase: Boolean = false): Int {
    var index = if (startIndex < 0) 0 else if (!ignoreCase && startIndex > length) length else startIndex
    while (index <= length - string.length) {
        if (ktoxRegionMatches(this, index, string, ignoreCase)) return index
        index += 1
    }
    return -1
}

fun String.indexOf(char: Char, startIndex: Int = 0, ignoreCase: Boolean = false): Int {
    var index = if (startIndex < 0) 0 else startIndex
    while (index < length) {
        if (ktoxCharEquals(this[index], char, ignoreCase)) return index
        index += 1
    }
    return -1
}

fun String.lastIndexOf(string: String, startIndex: Int = length - 1, ignoreCase: Boolean = false): Int {
    val latest = if (ignoreCase) length - 1 else length - string.length
    var index = if (startIndex > latest) latest else startIndex
    while (index >= 0) {
        if (ktoxRegionMatches(this, index, string, ignoreCase)) return index
        index -= 1
    }
    return -1
}

fun String.lastIndexOf(char: Char, startIndex: Int = length - 1, ignoreCase: Boolean = false): Int {
    var index = if (startIndex > length - 1) length - 1 else startIndex
    while (index >= 0) {
        if (ktoxCharEquals(this[index], char, ignoreCase)) return index
        index -= 1
    }
    return -1
}

fun CharSequence.contains(other: CharSequence, ignoreCase: Boolean = false): Boolean =
    toString().indexOf(other.toString(), 0, ignoreCase) >= 0

fun CharSequence.contains(char: Char, ignoreCase: Boolean = false): Boolean = toString().indexOf(char, 0, ignoreCase) >= 0

/**
 * The first of [strings] found in [text] from [startIndex] (the last, searching back, where [last] says), with where it
 * was found. A single string where case matters is the plain search of it, as Kotlin's own findAnyOf answers.
 */
fun ktoxFindAnyOf(text: String, strings: Collection<String>, startIndex: Int, ignoreCase: Boolean, last: Boolean): Pair<Int, String>? {
    if (!ignoreCase && strings.size == 1) {
        val string = strings.first()
        val found = if (last) text.lastIndexOf(string, startIndex) else text.indexOf(string, startIndex)
        return if (found < 0) null else Pair(found, string)
    }
    if (last) {
        var index = if (startIndex > text.length - 1) text.length - 1 else startIndex
        while (index >= 0) {
            for (candidate in strings) if (ktoxRegionMatches(text, index, candidate, ignoreCase)) return Pair(index, candidate)
            index -= 1
        }
    } else {
        var index = if (startIndex < 0) 0 else startIndex
        while (index <= text.length) {
            for (candidate in strings) if (ktoxRegionMatches(text, index, candidate, ignoreCase)) return Pair(index, candidate)
            index += 1
        }
    }
    return null
}

fun CharSequence.findAnyOf(strings: Collection<String>, startIndex: Int = 0, ignoreCase: Boolean = false): Pair<Int, String>? =
    ktoxFindAnyOf(toString(), strings, startIndex, ignoreCase, false)

fun CharSequence.findLastAnyOf(strings: Collection<String>, startIndex: Int = length - 1, ignoreCase: Boolean = false): Pair<Int, String>? =
    ktoxFindAnyOf(toString(), strings, startIndex, ignoreCase, true)

fun CharSequence.indexOfAny(strings: Collection<String>, startIndex: Int = 0, ignoreCase: Boolean = false): Int =
    ktoxFindAnyOf(toString(), strings, startIndex, ignoreCase, false)?.first ?: -1

fun CharSequence.lastIndexOfAny(strings: Collection<String>, startIndex: Int = length - 1, ignoreCase: Boolean = false): Int =
    ktoxFindAnyOf(toString(), strings, startIndex, ignoreCase, true)?.first ?: -1

fun String.regionMatches(thisOffset: Int, other: String, otherOffset: Int, length: Int, ignoreCase: Boolean = false): Boolean {
    if (otherOffset < 0 || thisOffset < 0 || thisOffset > this.length - length || otherOffset > other.length - length) return false
    var index = 0
    while (index < length) {
        if (!ktoxCharEquals(this[thisOffset + index], other[otherOffset + index], ignoreCase)) return false
        index += 1
    }
    return true
}

fun String?.equals(other: String?, ignoreCase: Boolean = false): Boolean {
    if (this == null) return other == null
    if (other == null || this.length != other.length) return false
    return ktoxRegionMatches(this, 0, other, ignoreCase)
}

fun CharSequence.indexOfAny(chars: CharArray, startIndex: Int = 0, ignoreCase: Boolean = false): Int {
    var index = if (startIndex < 0) 0 else startIndex
    while (index < length) {
        for (c in chars) if (ktoxCharEquals(this[index], c, ignoreCase)) return index
        index += 1
    }
    return -1
}

fun CharSequence.lastIndexOfAny(chars: CharArray, startIndex: Int = length - 1, ignoreCase: Boolean = false): Int {
    var index = if (startIndex > length - 1) length - 1 else startIndex
    while (index >= 0) {
        for (c in chars) if (ktoxCharEquals(this[index], c, ignoreCase)) return index
        index -= 1
    }
    return -1
}

fun String.compareTo(other: String, ignoreCase: Boolean = false): Int {
    if (!ignoreCase) return compareTo(other)
    val shorter = if (length < other.length) length else other.length
    var index = 0
    while (index < shorter) {
        var a = this[index]
        var b = other[index]
        if (a != b) {
            a = a.uppercaseChar()
            b = b.uppercaseChar()
            if (a != b) {
                a = a.lowercaseChar()
                b = b.lowercaseChar()
                if (a != b) return a.compareTo(b)
            }
        }
        index += 1
    }
    return length - other.length
}

fun String.replace(oldValue: String, newValue: String, ignoreCase: Boolean = false): String {
    var occurrence = indexOf(oldValue, 0, ignoreCase)
    if (occurrence < 0) return this
    // An empty string is found between every two characters, so the search steps on by one at least.
    val step = if (oldValue.length < 1) 1 else oldValue.length
    val result = StringBuilder()
    var copied = 0
    while (true) {
        result.append(substring(copied, occurrence))
        result.append(newValue)
        copied = occurrence + oldValue.length
        if (occurrence >= length) break
        occurrence = indexOf(oldValue, occurrence + step, ignoreCase)
        if (occurrence <= 0) break
    }
    result.append(substring(copied))
    return result.toString()
}

fun String.replaceFirst(oldValue: String, newValue: String, ignoreCase: Boolean = false): String {
    val index = indexOf(oldValue, 0, ignoreCase)
    return if (index < 0) this else replaceRange(index, index + oldValue.length, newValue)
}

fun String.replaceFirst(oldChar: Char, newChar: Char, ignoreCase: Boolean = false): String {
    val index = indexOf(oldChar, 0, ignoreCase)
    return if (index < 0) this else replaceRange(index, index + 1, newChar.toString())
}

fun String.replaceAfter(delimiter: String, replacement: String, missingDelimiterValue: String = this): String {
    val index = indexOf(delimiter)
    return if (index == -1) missingDelimiterValue else replaceRange(index + delimiter.length, length, replacement)
}

fun String.replaceAfter(delimiter: Char, replacement: String, missingDelimiterValue: String = this): String {
    val index = indexOf(delimiter)
    return if (index == -1) missingDelimiterValue else replaceRange(index + 1, length, replacement)
}

fun String.replaceAfterLast(delimiter: String, replacement: String, missingDelimiterValue: String = this): String {
    val index = lastIndexOf(delimiter)
    return if (index == -1) missingDelimiterValue else replaceRange(index + delimiter.length, length, replacement)
}

fun String.replaceAfterLast(delimiter: Char, replacement: String, missingDelimiterValue: String = this): String {
    val index = lastIndexOf(delimiter)
    return if (index == -1) missingDelimiterValue else replaceRange(index + 1, length, replacement)
}

fun String.replaceBefore(delimiter: String, replacement: String, missingDelimiterValue: String = this): String {
    val index = indexOf(delimiter)
    return if (index == -1) missingDelimiterValue else replaceRange(0, index, replacement)
}

fun String.replaceBefore(delimiter: Char, replacement: String, missingDelimiterValue: String = this): String {
    val index = indexOf(delimiter)
    return if (index == -1) missingDelimiterValue else replaceRange(0, index, replacement)
}

fun String.replaceBeforeLast(delimiter: String, replacement: String, missingDelimiterValue: String = this): String {
    val index = lastIndexOf(delimiter)
    return if (index == -1) missingDelimiterValue else replaceRange(0, index, replacement)
}

fun String.replaceBeforeLast(delimiter: Char, replacement: String, missingDelimiterValue: String = this): String {
    val index = lastIndexOf(delimiter)
    return if (index == -1) missingDelimiterValue else replaceRange(0, index, replacement)
}

fun String.replace(oldChar: Char, newChar: Char, ignoreCase: Boolean = false): String {
    val result = StringBuilder()
    for (c in this) result.append(if (ktoxCharEquals(c, oldChar, ignoreCase)) newChar else c)
    return result.toString()
}

fun CharSequence.split(vararg delimiters: Char, ignoreCase: Boolean = false, limit: Int = 0): List<String> {
    if (limit < 0) throw IllegalArgumentException("Limit must be non-negative, but was " + limit)
    val text = toString()
    val result = mutableListOf<String>()
    var start = 0
    var index = 0
    while (index < text.length) {
        if (limit > 0 && result.size == limit - 1) break
        var matched = false
        for (d in delimiters) if (ktoxCharEquals(text[index], d, ignoreCase)) matched = true
        if (matched) {
            result.add(text.substring(start, index))
            start = index + 1
        }
        index += 1
    }
    result.add(text.substring(start))
    return result
}

fun CharSequence.split(vararg delimiters: String, ignoreCase: Boolean = false, limit: Int = 0): List<String> {
    if (limit < 0) throw IllegalArgumentException("Limit must be non-negative, but was " + limit)
    val text = toString()
    val result = mutableListOf<String>()
    if (delimiters.size == 1 && delimiters[0].isNotEmpty()) {
        // One delimiter: each piece up to the next one.
        val delimiter = delimiters[0]
        var current = 0
        var next = text.indexOf(delimiter, current, ignoreCase)
        if (next == -1 || limit == 1) return listOf(text)
        while (next != -1) {
            result.add(text.substring(current, next))
            current = next + delimiter.length
            if (limit > 0 && result.size == limit - 1) break
            next = text.indexOf(delimiter, current, ignoreCase)
        }
        result.add(text.substring(current))
        return result
    }
    // Several, or an empty one: the earliest of them each time, an empty match stepping on by one character.
    val strings = delimiters.toList()
    var start = 0
    var search = 0
    var counted = 0
    while (true) {
        counted += 1
        if ((limit > 0 && counted >= limit) || search > text.length) break
        val match = ktoxFindAnyOf(text, strings, search, ignoreCase, false) ?: break
        result.add(text.substring(start, match.first))
        start = match.first + match.second.length
        search = start + if (match.second.isEmpty()) 1 else 0
    }
    result.add(text.substring(start))
    return result
}

fun String.substringBeforeLast(delimiter: String, missingDelimiterValue: String = this): String {
    val index = lastIndexOf(delimiter)
    return if (index == -1) missingDelimiterValue else substring(0, index)
}

fun String.substringAfterLast(delimiter: String, missingDelimiterValue: String = this): String {
    val index = lastIndexOf(delimiter)
    return if (index == -1) missingDelimiterValue else substring(index + delimiter.length)
}

inline fun String.trim(predicate: (Char) -> Boolean): String {
    var start = 0
    var end = length - 1
    while (start <= end && predicate(this[start])) start += 1
    while (end >= start && predicate(this[end])) end -= 1
    return substring(start, end + 1)
}

inline fun String.trimStart(predicate: (Char) -> Boolean): String {
    var start = 0
    while (start < length && predicate(this[start])) start += 1
    return substring(start)
}

inline fun String.trimEnd(predicate: (Char) -> Boolean): String {
    var end = length - 1
    while (end >= 0 && predicate(this[end])) end -= 1
    return substring(0, end + 1)
}

inline fun CharSequence.trim(predicate: (Char) -> Boolean): CharSequence = toString().trim(predicate)

inline fun CharSequence.trimStart(predicate: (Char) -> Boolean): CharSequence = toString().trimStart(predicate)

inline fun CharSequence.trimEnd(predicate: (Char) -> Boolean): CharSequence = toString().trimEnd(predicate)

fun String?.toBoolean(): Boolean = this != null && this.lowercase() == "true"

fun String.toBooleanStrict(): Boolean =
    when (this) {
        "true" -> true
        "false" -> false
        else -> throw IllegalArgumentException("The string doesn't represent a boolean value: " + this)
    }

fun String.toBooleanStrictOrNull(): Boolean? =
    when (this) {
        "true" -> true
        "false" -> false
        else -> null
    }

// ---------------------------------------------------------------------------------------------------------------------
// A text read as the JVM reads a double (Double.parseDouble's grammar), once: whitespace (every char <= ' ') around the
// number, a sign, NaN and Infinity, a hexadecimal number with its binary exponent, a decimal number with an optional
// exponent, and a trailing f/F/d/D; anything else is no number. The validated decimal is converted by the runtime's one
// primitive, java.lang.Double.parseDouble (core's RUNTIME_PRIMITIVE: a target renders it as its own correctly rounded
// conversion), the hexadecimal one by arithmetic. A target whose own parser reads this grammar keeps it (lua, JS).
// ---------------------------------------------------------------------------------------------------------------------

private fun ktoxHexDigit(c: Char): Int =
    when (c) {
        in '0'..'9' -> c - '0'
        in 'a'..'f' -> 10 + (c - 'a')
        in 'A'..'F' -> 10 + (c - 'A')
        else -> -1
    }

/** `digits[.digits][(e|E)[+-]digits]` with at least one digit before the exponent, as the JVM reads it. */
private fun ktoxIsJvmDecimal(s: String): Boolean {
    var i = 0
    var digits = 0
    while (i < s.length && s[i] in '0'..'9') {
        i += 1
        digits += 1
    }
    if (i < s.length && s[i] == '.') {
        i += 1
        while (i < s.length && s[i] in '0'..'9') {
            i += 1
            digits += 1
        }
    }
    if (digits == 0) return false
    if (i < s.length && (s[i] == 'e' || s[i] == 'E')) {
        i += 1
        if (i < s.length && (s[i] == '+' || s[i] == '-')) i += 1
        var exponentDigits = 0
        while (i < s.length && s[i] in '0'..'9') {
            i += 1
            exponentDigits += 1
        }
        if (exponentDigits == 0) return false
    }
    return i == s.length
}

/** The value of `hexdigits[.hexdigits](p|P)[+-]digits` (what follows `0x`), or null where it is not one. */
private fun ktoxHexDouble(s: String): Double? {
    var i = 0
    var value = 0.0
    var digits = 0
    var fractionDigits = 0
    while (i < s.length && ktoxHexDigit(s[i]) >= 0) {
        value = value * 16 + ktoxHexDigit(s[i])
        i += 1
        digits += 1
    }
    if (i < s.length && s[i] == '.') {
        i += 1
        while (i < s.length && ktoxHexDigit(s[i]) >= 0) {
            value = value * 16 + ktoxHexDigit(s[i])
            i += 1
            digits += 1
            fractionDigits += 1
        }
    }
    if (digits == 0 || i >= s.length || (s[i] != 'p' && s[i] != 'P')) return null
    i += 1
    var exponentNegative = false
    if (i < s.length && (s[i] == '+' || s[i] == '-')) {
        exponentNegative = s[i] == '-'
        i += 1
    }
    var exponent = 0
    var exponentDigits = 0
    while (i < s.length && s[i] in '0'..'9') {
        exponent = exponent * 10 + (s[i] - '0')
        i += 1
        exponentDigits += 1
    }
    if (exponentDigits == 0 || i != s.length) return null
    var scale = (if (exponentNegative) -exponent else exponent) - 4 * fractionDigits
    while (scale > 0) {
        value *= 2.0
        scale -= 1
    }
    while (scale < 0) {
        value /= 2.0
        scale += 1
    }
    return value
}

private fun ktoxJvmDoubleOrNull(text: String): Double? {
    val trimmed = text.trim { it <= ' ' }
    if (trimmed.isEmpty()) return null
    val negative = trimmed[0] == '-'
    val body = if (trimmed[0] == '-' || trimmed[0] == '+') trimmed.substring(1) else trimmed
    if (body.isEmpty()) return null
    if (body == "NaN") return Double.NaN
    val magnitude: Double =
        if (body == "Infinity") {
            Double.POSITIVE_INFINITY
        } else {
            val last = body[body.length - 1]
            val unsuffixed = if (last == 'f' || last == 'F' || last == 'd' || last == 'D') body.substring(0, body.length - 1) else body
            if (unsuffixed.length >= 2 && unsuffixed[0] == '0' && (unsuffixed[1] == 'x' || unsuffixed[1] == 'X')) {
                ktoxHexDouble(unsuffixed.substring(2)) ?: return null
            } else {
                if (!ktoxIsJvmDecimal(unsuffixed)) return null
                java.lang.Double.parseDouble(unsuffixed)
            }
        }
    return if (negative) -magnitude else magnitude
}

fun String.toDoubleOrNull(): Double? = ktoxJvmDoubleOrNull(this)

fun String.toDouble(): Double {
    val value = ktoxJvmDoubleOrNull(this)
    if (value != null) return value
    val trimmed = this.trim { it <= ' ' }
    throw NumberFormatException(if (trimmed.isEmpty()) "empty String" else "For input string: \"" + trimmed + "\"")
}

fun String.toFloatOrNull(): Float? = ktoxJvmDoubleOrNull(this)?.toFloat()

fun String.toFloat(): Float = this.toDouble().toFloat()

fun String.toByteOrNull(): Byte? {
    val value = toIntOrNull() ?: return null
    if (value < -128 || value > 127) return null
    return value.toByte()
}

fun String.toShortOrNull(): Short? {
    val value = toIntOrNull() ?: return null
    if (value < -32768 || value > 32767) return null
    return value.toShort()
}

fun Int.digitToChar(): Char {
    if (this < 0 || this > 9) throw IllegalArgumentException("Int " + this + " is not a decimal digit")
    return '0' + this
}

infix fun CharSequence.zip(other: CharSequence): List<Pair<Char, Char>> {
    val size = if (length < other.length) length else other.length
    val result = mutableListOf<Pair<Char, Char>>()
    var index = 0
    while (index < size) {
        result.add(Pair(this[index], other[index]))
        index += 1
    }
    return result
}

fun String.replaceRange(startIndex: Int, endIndex: Int, replacement: CharSequence): String {
    if (endIndex < startIndex) throw IndexOutOfBoundsException("End index (" + endIndex + ") is less than start index (" + startIndex + ").")
    return substring(0, startIndex) + replacement.toString() + substring(endIndex)
}

fun String.replaceRange(range: IntRange, replacement: CharSequence): String = replaceRange(range.first, range.last + 1, replacement)

fun String.removeRange(startIndex: Int, endIndex: Int): String {
    if (endIndex < startIndex) throw IndexOutOfBoundsException("End index (" + endIndex + ") is less than start index (" + startIndex + ").")
    return substring(0, startIndex) + substring(endIndex)
}

fun String.removeRange(range: IntRange): String = removeRange(range.first, range.last + 1)

fun String.prependIndent(indent: String = "    "): String {
    val result = StringBuilder()
    var first = true
    for (line in lines()) {
        if (!first) result.append("\n")
        first = false
        if (line.isBlank()) {
            result.append(if (line.length < indent.length) indent else line)
        } else {
            result.append(indent + line)
        }
    }
    return result.toString()
}

/** The width of a line's leading whitespace, its whole length when it is all whitespace. */
fun ktoxIndentWidth(line: String): Int {
    var index = 0
    while (index < line.length && line[index].isWhitespace()) index += 1
    return index
}

fun String.replaceIndent(newIndent: String = ""): String {
    val lines = lines()
    var minimum = -1
    for (line in lines) {
        if (line.isNotBlank()) {
            val width = ktoxIndentWidth(line)
            if (minimum == -1 || width < minimum) minimum = width
        }
    }
    if (minimum == -1) minimum = 0
    val result = StringBuilder()
    var first = true
    var index = 0
    for (line in lines) {
        val edge = index == 0 || index == lines.size - 1
        index += 1
        if (edge && line.isBlank()) continue
        if (!first) result.append("\n")
        first = false
        val cut = if (line.length >= minimum) line.substring(minimum) else ""
        result.append(newIndent + cut)
    }
    return result.toString()
}

fun String.replaceIndentByMargin(newIndent: String = "", marginPrefix: String = "|"): String {
    if (marginPrefix.isBlank()) throw IllegalArgumentException("marginPrefix must be non-blank string.")
    val lines = lines()
    val result = StringBuilder()
    var first = true
    var index = 0
    for (line in lines) {
        val edge = index == 0 || index == lines.size - 1
        index += 1
        if (edge && line.isBlank()) continue
        if (!first) result.append("\n")
        first = false
        val start = ktoxIndentWidth(line)
        if (start < line.length && ktoxRegionMatches(line, start, marginPrefix, false)) {
            result.append(newIndent + line.substring(start + marginPrefix.length))
        } else {
            result.append(line)
        }
    }
    return result.toString()
}

fun CharSequence.commonSuffixWith(other: CharSequence, ignoreCase: Boolean = false): String {
    val thisLength = length
    val otherLength = other.length
    val shortest = if (thisLength < otherLength) thisLength else otherLength
    var index = 0
    while (index < shortest && ktoxCharEquals(this[thisLength - index - 1], other[otherLength - index - 1], ignoreCase)) index += 1
    return toString().substring(thisLength - index)
}

fun String.removeSurrounding(prefix: CharSequence, suffix: CharSequence): String {
    if (length >= prefix.length + suffix.length && startsWith(prefix.toString()) && endsWith(suffix.toString())) {
        return substring(prefix.length, length - suffix.length)
    }
    return this
}

fun String.removeSurrounding(delimiter: CharSequence): String = removeSurrounding(delimiter, delimiter)

// ---------------------------------------------------------------------------------------------------------------------
// The forms that take a Random: drawn from the Random given, as the standard library's source draws, so a seeded
// Random shuffles and picks as the JVM does.
// ---------------------------------------------------------------------------------------------------------------------

fun <T> MutableList<T>.shuffle(random: kotlin.random.Random) {
    var i = size - 1
    while (i >= 1) {
        val j = random.nextInt(i + 1)
        val held = this[j]
        this[j] = this[i]
        this[i] = held
        i -= 1
    }
}

fun <T> Iterable<T>.shuffled(random: kotlin.random.Random): List<T> {
    val list = toMutableList()
    list.shuffle(random)
    return list
}

fun <T> Collection<T>.random(random: kotlin.random.Random): T {
    if (isEmpty()) throw NoSuchElementException("Collection is empty.")
    return elementAt(random.nextInt(size))
}

fun <T> Collection<T>.randomOrNull(random: kotlin.random.Random): T? {
    if (isEmpty()) return null
    return elementAt(random.nextInt(size))
}

// ---------------------------------------------------------------------------------------------------------------------
// A sequence's maxBy and minBy, and a text's lines, as the standard library's source answers them.
// ---------------------------------------------------------------------------------------------------------------------

inline fun <T, R : Comparable<R>> Sequence<T>.maxBy(selector: (T) -> R): T {
    val iterator = iterator()
    if (!iterator.hasNext()) throw NoSuchElementException()
    var best = iterator.next()
    var bestValue = selector(best)
    while (iterator.hasNext()) {
        val element = iterator.next()
        val value = selector(element)
        if (bestValue < value) {
            best = element
            bestValue = value
        }
    }
    return best
}

inline fun <T, R : Comparable<R>> Sequence<T>.minBy(selector: (T) -> R): T {
    val iterator = iterator()
    if (!iterator.hasNext()) throw NoSuchElementException()
    var best = iterator.next()
    var bestValue = selector(best)
    while (iterator.hasNext()) {
        val element = iterator.next()
        val value = selector(element)
        if (bestValue > value) {
            best = element
            bestValue = value
        }
    }
    return best
}

fun CharSequence.lines(): List<String> = split("\r\n", "\n", "\r")

fun CharSequence.lineSequence(): Sequence<String> = lines().asSequence()

// ---------------------------------------------------------------------------------------------------------------------
// An array's and a CharSequence's `...To` functions: what each answers added to the destination given, as the
// standard library's source adds it - a set destination keeps one of each, an Appendable takes each character.
// ---------------------------------------------------------------------------------------------------------------------

inline fun <T, C : MutableCollection<in T>> Array<out T>.filterTo(destination: C, predicate: (T) -> Boolean): C {
    for (element in this) if (predicate(element)) destination.add(element)
    return destination
}

inline fun <T, C : MutableCollection<in T>> Array<out T>.filterNotTo(destination: C, predicate: (T) -> Boolean): C {
    for (element in this) if (!predicate(element)) destination.add(element)
    return destination
}

fun <C : MutableCollection<in T>, T : Any> Array<out T?>.filterNotNullTo(destination: C): C {
    for (element in this) if (element != null) destination.add(element)
    return destination
}

inline fun <T, C : MutableCollection<in T>> Array<out T>.filterIndexedTo(destination: C, predicate: (index: Int, T) -> Boolean): C {
    var index = 0
    for (element in this) {
        if (predicate(index, element)) destination.add(element)
        index += 1
    }
    return destination
}

inline fun <T, R, C : MutableCollection<in R>> Array<out T>.mapTo(destination: C, transform: (T) -> R): C {
    for (element in this) destination.add(transform(element))
    return destination
}

inline fun <T, R : Any, C : MutableCollection<in R>> Array<out T>.mapNotNullTo(destination: C, transform: (T) -> R?): C {
    for (element in this) {
        val mapped = transform(element)
        if (mapped != null) destination.add(mapped)
    }
    return destination
}

inline fun <T, R, C : MutableCollection<in R>> Array<out T>.mapIndexedTo(destination: C, transform: (index: Int, T) -> R): C {
    var index = 0
    for (element in this) {
        destination.add(transform(index, element))
        index += 1
    }
    return destination
}

inline fun <T, R : Any, C : MutableCollection<in R>> Array<out T>.mapIndexedNotNullTo(
    destination: C,
    transform: (index: Int, T) -> R?,
): C {
    var index = 0
    for (element in this) {
        val mapped = transform(index, element)
        if (mapped != null) destination.add(mapped)
        index += 1
    }
    return destination
}

inline fun <T, R, C : MutableCollection<in R>> Array<out T>.flatMapTo(destination: C, transform: (T) -> Iterable<R>): C {
    for (element in this) for (inner in transform(element)) destination.add(inner)
    return destination
}

inline fun <T, R, C : MutableCollection<in R>> Array<out T>.flatMapIndexedTo(
    destination: C,
    transform: (index: Int, T) -> Iterable<R>,
): C {
    var index = 0
    for (element in this) {
        for (inner in transform(index, element)) destination.add(inner)
        index += 1
    }
    return destination
}

inline fun <T, K, V, M : MutableMap<in K, in V>> Array<out T>.associateTo(destination: M, transform: (T) -> Pair<K, V>): M {
    for (element in this) {
        val pair = transform(element)
        destination.put(pair.first, pair.second)
    }
    return destination
}

inline fun <T, K, M : MutableMap<in K, in T>> Array<out T>.associateByTo(destination: M, keySelector: (T) -> K): M {
    for (element in this) destination.put(keySelector(element), element)
    return destination
}

inline fun <T, K, V, M : MutableMap<in K, in V>> Array<out T>.associateByTo(
    destination: M,
    keySelector: (T) -> K,
    valueTransform: (T) -> V,
): M {
    for (element in this) destination.put(keySelector(element), valueTransform(element))
    return destination
}

inline fun <K, V, M : MutableMap<in K, in V>> Array<out K>.associateWithTo(destination: M, valueSelector: (K) -> V): M {
    for (element in this) destination.put(element, valueSelector(element))
    return destination
}

inline fun <T, K, M : MutableMap<in K, MutableList<T>>> Array<out T>.groupByTo(destination: M, keySelector: (T) -> K): M {
    for (element in this) {
        val key = keySelector(element)
        val held = destination.get(key)
        if (held == null) {
            val list = mutableListOf<T>()
            destination.put(key, list)
            list.add(element)
        } else {
            held.add(element)
        }
    }
    return destination
}

fun <T, A : Appendable> Array<out T>.joinTo(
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
        count++
        if (count > 1) buffer.append(separator)
        if (limit >= 0 && count > limit) break
        if (transform != null) buffer.append(transform(element)) else buffer.append(element.toString())
    }
    if (limit >= 0 && count > limit) buffer.append(truncated)
    buffer.append(postfix)
    return buffer
}

inline fun <C : Appendable> CharSequence.filterTo(destination: C, predicate: (Char) -> Boolean): C {
    for (element in this) if (predicate(element)) destination.append(element)
    return destination
}

inline fun <C : Appendable> CharSequence.filterNotTo(destination: C, predicate: (Char) -> Boolean): C {
    for (element in this) if (!predicate(element)) destination.append(element)
    return destination
}

inline fun <C : Appendable> CharSequence.filterIndexedTo(destination: C, predicate: (index: Int, Char) -> Boolean): C {
    var index = 0
    for (element in this) {
        if (predicate(index, element)) destination.append(element)
        index += 1
    }
    return destination
}

inline fun <R, C : MutableCollection<in R>> CharSequence.mapTo(destination: C, transform: (Char) -> R): C {
    for (element in this) destination.add(transform(element))
    return destination
}

inline fun <R : Any, C : MutableCollection<in R>> CharSequence.mapNotNullTo(destination: C, transform: (Char) -> R?): C {
    for (element in this) {
        val mapped = transform(element)
        if (mapped != null) destination.add(mapped)
    }
    return destination
}

inline fun <R, C : MutableCollection<in R>> CharSequence.mapIndexedTo(destination: C, transform: (index: Int, Char) -> R): C {
    var index = 0
    for (element in this) {
        destination.add(transform(index, element))
        index += 1
    }
    return destination
}

inline fun <R, C : MutableCollection<in R>> CharSequence.flatMapTo(destination: C, transform: (Char) -> Iterable<R>): C {
    for (element in this) for (inner in transform(element)) destination.add(inner)
    return destination
}

inline fun <K, V, M : MutableMap<in K, in V>> CharSequence.associateTo(destination: M, transform: (Char) -> Pair<K, V>): M {
    for (element in this) {
        val pair = transform(element)
        destination.put(pair.first, pair.second)
    }
    return destination
}

inline fun <K, M : MutableMap<in K, in Char>> CharSequence.associateByTo(destination: M, keySelector: (Char) -> K): M {
    for (element in this) destination.put(keySelector(element), element)
    return destination
}

inline fun <V, M : MutableMap<in Char, in V>> CharSequence.associateWithTo(destination: M, valueSelector: (Char) -> V): M {
    for (element in this) destination.put(element, valueSelector(element))
    return destination
}

inline fun <K, M : MutableMap<in K, MutableList<Char>>> CharSequence.groupByTo(destination: M, keySelector: (Char) -> K): M {
    for (element in this) {
        val key = keySelector(element)
        val held = destination.get(key)
        if (held == null) {
            val list = mutableListOf<Char>()
            destination.put(key, list)
            list.add(element)
        } else {
            held.add(element)
        }
    }
    return destination
}

fun <C : MutableCollection<in Char>> CharSequence.toCollection(destination: C): C {
    for (element in this) destination.add(element)
    return destination
}

// ---------------------------------------------------------------------------------------------------------------------
// A Double's and a Float's mod: the remainder with the divisor's sign, as Kotlin's source answers it.
// ---------------------------------------------------------------------------------------------------------------------

fun Double.mod(other: Double): Double {
    val remainder = this % other
    return if (remainder != 0.0 && (remainder < 0.0) != (other < 0.0)) remainder + other else remainder
}

fun Float.mod(other: Float): Float {
    val remainder = this % other
    return if (remainder != 0.0f && (remainder < 0.0f) != (other < 0.0f)) remainder + other else remainder
}

// ---------------------------------------------------------------------------------------------------------------------
// A sequence's `...To` functions, and the ones a target's own sequence lacked: what each adds to the destination
// given, and what each answers, as the standard library's source does - a set destination keeps one of each.
// ---------------------------------------------------------------------------------------------------------------------

fun <T, C : MutableCollection<in T>> Sequence<T>.toCollection(destination: C): C {
    for (item in this) destination.add(item)
    return destination
}

inline fun <T, C : MutableCollection<in T>> Sequence<T>.filterTo(destination: C, predicate: (T) -> Boolean): C {
    for (element in this) if (predicate(element)) destination.add(element)
    return destination
}

inline fun <T, C : MutableCollection<in T>> Sequence<T>.filterNotTo(destination: C, predicate: (T) -> Boolean): C {
    for (element in this) if (!predicate(element)) destination.add(element)
    return destination
}

fun <C : MutableCollection<in T>, T : Any> Sequence<T?>.filterNotNullTo(destination: C): C {
    for (element in this) if (element != null) destination.add(element)
    return destination
}

inline fun <T, C : MutableCollection<in T>> Sequence<T>.filterIndexedTo(destination: C, predicate: (index: Int, T) -> Boolean): C {
    var index = 0
    for (element in this) {
        if (predicate(index, element)) destination.add(element)
        index += 1
    }
    return destination
}

inline fun <T, R, C : MutableCollection<in R>> Sequence<T>.mapTo(destination: C, transform: (T) -> R): C {
    for (item in this) destination.add(transform(item))
    return destination
}

inline fun <T, R, C : MutableCollection<in R>> Sequence<T>.mapIndexedTo(destination: C, transform: (index: Int, T) -> R): C {
    var index = 0
    for (item in this) {
        destination.add(transform(index, item))
        index += 1
    }
    return destination
}

inline fun <T, R : Any, C : MutableCollection<in R>> Sequence<T>.mapNotNullTo(destination: C, transform: (T) -> R?): C {
    for (item in this) {
        val mapped = transform(item)
        if (mapped != null) destination.add(mapped)
    }
    return destination
}

inline fun <T, R : Any, C : MutableCollection<in R>> Sequence<T>.mapIndexedNotNullTo(
    destination: C,
    transform: (index: Int, T) -> R?,
): C {
    var index = 0
    for (item in this) {
        val mapped = transform(index, item)
        if (mapped != null) destination.add(mapped)
        index += 1
    }
    return destination
}

@OptIn(kotlin.experimental.ExperimentalTypeInference::class)
@OverloadResolutionByLambdaReturnType
inline fun <T, R, C : MutableCollection<in R>> Sequence<T>.flatMapTo(destination: C, transform: (T) -> Iterable<R>): C {
    for (element in this) {
        for (item in transform(element)) destination.add(item)
    }
    return destination
}

@OptIn(kotlin.experimental.ExperimentalTypeInference::class)
@OverloadResolutionByLambdaReturnType
inline fun <T, R, C : MutableCollection<in R>> Sequence<T>.flatMapIndexedTo(
    destination: C,
    transform: (index: Int, T) -> Iterable<R>,
): C {
    var index = 0
    for (element in this) {
        for (item in transform(index, element)) destination.add(item)
        index += 1
    }
    return destination
}

inline fun <T, K, V, M : MutableMap<in K, in V>> Sequence<T>.associateTo(destination: M, transform: (T) -> Pair<K, V>): M {
    for (element in this) {
        val pair = transform(element)
        destination.put(pair.first, pair.second)
    }
    return destination
}

inline fun <T, K, M : MutableMap<in K, in T>> Sequence<T>.associateByTo(destination: M, keySelector: (T) -> K): M {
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

inline fun <K, V, M : MutableMap<in K, in V>> Sequence<K>.associateWithTo(destination: M, valueSelector: (K) -> V): M {
    for (element in this) destination.put(element, valueSelector(element))
    return destination
}

inline fun <T, K, M : MutableMap<in K, MutableList<T>>> Sequence<T>.groupByTo(destination: M, keySelector: (T) -> K): M {
    for (element in this) {
        val key = keySelector(element)
        val held = destination.get(key)
        if (held == null) {
            val list = mutableListOf<T>()
            destination.put(key, list)
            list.add(element)
        } else {
            held.add(element)
        }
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
        val held = destination.get(key)
        if (held == null) {
            val list = mutableListOf<V>()
            destination.put(key, list)
            list.add(valueTransform(element))
        } else {
            held.add(valueTransform(element))
        }
    }
    return destination
}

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
        count++
        if (count > 1) buffer.append(separator)
        if (limit >= 0 && count > limit) break
        if (transform != null) buffer.append(transform(element)) else buffer.append(element.toString())
    }
    if (limit >= 0 && count > limit) buffer.append(truncated)
    buffer.append(postfix)
    return buffer
}

inline fun <T, R, C : MutableCollection<in R>> Sequence<T>.flatMapTo(destination: C, transform: (T) -> Sequence<R>): C {
    for (element in this) {
        for (item in transform(element)) destination.add(item)
    }
    return destination
}

inline fun <T, R, C : MutableCollection<in R>> Sequence<T>.flatMapIndexedTo(
    destination: C,
    transform: (index: Int, T) -> Sequence<R>,
): C {
    var index = 0
    for (element in this) {
        for (item in transform(index, element)) destination.add(item)
        index += 1
    }
    return destination
}

fun <T> Sequence<T>.toHashSet(): HashSet<T> = toCollection(HashSet<T>())

fun <T> Sequence<T>?.orEmpty(): Sequence<T> = this ?: emptySequence<T>()

inline fun <T, R : Any> Sequence<T>.firstNotNullOfOrNull(transform: (T) -> R?): R? {
    for (element in this) {
        val result = transform(element)
        if (result != null) return result
    }
    return null
}

inline fun <T, R : Any> Sequence<T>.firstNotNullOf(transform: (T) -> R?): R =
    firstNotNullOfOrNull(transform) ?: throw NoSuchElementException("No element of the sequence was transformed to a non-null value.")

inline fun <T, R> Sequence<T>.maxOfWithOrNull(comparator: Comparator<in R>, selector: (T) -> R): R? {
    val iterator = iterator()
    if (!iterator.hasNext()) return null
    var maxValue = selector(iterator.next())
    while (iterator.hasNext()) {
        val v = selector(iterator.next())
        if (comparator.compare(maxValue, v) < 0) maxValue = v
    }
    return maxValue
}

inline fun <T, R> Sequence<T>.maxOfWith(comparator: Comparator<in R>, selector: (T) -> R): R {
    val iterator = iterator()
    if (!iterator.hasNext()) throw NoSuchElementException()
    var maxValue = selector(iterator.next())
    while (iterator.hasNext()) {
        val v = selector(iterator.next())
        if (comparator.compare(maxValue, v) < 0) maxValue = v
    }
    return maxValue
}

inline fun <T, R> Sequence<T>.minOfWithOrNull(comparator: Comparator<in R>, selector: (T) -> R): R? {
    val iterator = iterator()
    if (!iterator.hasNext()) return null
    var minValue = selector(iterator.next())
    while (iterator.hasNext()) {
        val v = selector(iterator.next())
        if (comparator.compare(minValue, v) > 0) minValue = v
    }
    return minValue
}

inline fun <T, R> Sequence<T>.minOfWith(comparator: Comparator<in R>, selector: (T) -> R): R {
    val iterator = iterator()
    if (!iterator.hasNext()) throw NoSuchElementException()
    var minValue = selector(iterator.next())
    while (iterator.hasNext()) {
        val v = selector(iterator.next())
        if (comparator.compare(minValue, v) > 0) minValue = v
    }
    return minValue
}

fun <T, R> Sequence<Pair<T, R>>.unzip(): Pair<List<T>, List<R>> {
    val listT = ArrayList<T>()
    val listR = ArrayList<R>()
    for (pair in this) {
        listT.add(pair.first)
        listR.add(pair.second)
    }
    return listT to listR
}

fun <T> Sequence<T>.plusElement(element: T): Sequence<T> = plus(element)

fun <T> Sequence<T>.minusElement(element: T): Sequence<T> = minus(element)

fun <T, R : Any> Sequence<T>.mapIndexedNotNull(transform: (index: Int, T) -> R?): Sequence<R> =
    withIndex().mapNotNull { transform(it.index, it.value) }

@OptIn(kotlin.experimental.ExperimentalTypeInference::class)
@OverloadResolutionByLambdaReturnType
fun <T, R> Sequence<T>.flatMapIndexed(transform: (index: Int, T) -> Iterable<R>): Sequence<R> =
    withIndex().flatMap { transform(it.index, it.value) }

fun <T, R> Sequence<T>.flatMapIndexed(transform: (index: Int, T) -> Sequence<R>): Sequence<R> =
    withIndex().flatMap { transform(it.index, it.value) }

fun <T : Any> Sequence<T?>.requireNoNulls(): Sequence<T> =
    map { it ?: throw IllegalArgumentException("null element found in $this.") }

// ---------------------------------------------------------------------------------------------------------------------
// A Long's bit counts, single bits and rotations, Kotlin's, from its two 32-bit halves and the Int's own: a target
// whose Long is a double holds each half, and each power of two, exactly.
// ---------------------------------------------------------------------------------------------------------------------

fun Long.countOneBits(): Int = (this ushr 32).toInt().countOneBits() + this.toInt().countOneBits()

fun Long.countLeadingZeroBits(): Int {
    val high = (this ushr 32).toInt()
    return if (high != 0) high.countLeadingZeroBits() else 32 + this.toInt().countLeadingZeroBits()
}

fun Long.countTrailingZeroBits(): Int {
    val low = this.toInt()
    return if (low != 0) low.countTrailingZeroBits() else 32 + (this ushr 32).toInt().countTrailingZeroBits()
}

fun Long.takeHighestOneBit(): Long = if (this == 0L) 0L else 1L shl (63 - countLeadingZeroBits())

fun Long.takeLowestOneBit(): Long = if (this == 0L) 0L else 1L shl countTrailingZeroBits()

fun Long.rotateLeft(bitCount: Int): Long = (this shl bitCount) or (this ushr (64 - bitCount))

fun Long.rotateRight(bitCount: Int): Long = (this ushr bitCount) or (this shl (64 - bitCount))
