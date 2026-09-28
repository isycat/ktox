package conformance.languageshapes6.comparatorsanobjectalambdacomparebychainsreversedmaxwithandm

data class Emp(val name: String, val age: Int, val dept: String)

fun probe(): String {
    val es = listOf(Emp("bo", 30, "y"), Emp("al", 25, "x"), Emp("cy", 30, "x"))
    val byAge = object : Comparator<Emp> {
        override fun compare(a: Emp, b: Emp): Int = a.age - b.age
    }
    val lam = Comparator<Emp> { a, b -> a.name.compareTo(b.name) }
    val chain = compareBy<Emp> { it.dept }.thenByDescending { it.age }.thenBy { it.name }
    val s1 = es.sortedWith(byAge).map { it.name }
    val s2 = es.sortedWith(lam.reversed()).map { it.name }
    val s3 = es.sortedWith(chain).map { it.name }
    val oldest = es.maxWithOrNull(byAge)?.name
    val youngest = es.minWithOrNull(compareBy { it.age })?.name
    val sortedNames = es.map { it.name }.sortedWith(naturalOrder<String>().reversed())
    return "" + s1 + s2 + "|" + s3 + "|" + oldest + youngest + "|" + sortedNames + "|" + listOf(3, 1, 2).sortedWith(reverseOrder())
}
