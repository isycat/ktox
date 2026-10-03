package conformance.sortedcollections.atreemaportreesetisbuiltbytheconstructoritcalls

import java.util.SortedMap
import java.util.SortedSet
import java.util.TreeMap
import java.util.TreeSet

fun probe(): String {
    val byLength = compareBy<String> { it.length }
    val empty = TreeMap<String, Int>()
    empty["b"] = 2
    empty["a"] = 1
    val ordered = TreeMap<String, Int>(byLength)
    ordered["xyz"] = 3
    ordered["q"] = 1
    ordered["zw"] = 2
    ordered["ab"] = 20
    val copied = TreeMap(mapOf("b" to 2, "a" to 1))
    val sortedSource: SortedMap<String, Int> = ordered
    val keepsComparator = TreeMap(sortedSource)
    keepsComparator["mn"] = 7
    val set = TreeSet<String>(byLength)
    set.add("pq")
    val added = set.add("rs")
    set.add("a")
    val fromList = TreeSet(listOf(3, 1, 2))
    val sortedSet: SortedSet<String> = set
    val setCopy = TreeSet(sortedSet)
    setCopy.add("zz")
    return "" + empty + "," + ordered + "," + copied + "," + keepsComparator + "," + set + "," + added + "," +
        fromList + "," + setCopy + "," + TreeSet<Int>()
}
