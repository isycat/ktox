package conformance.languageshapes4.comparatorswiththenbydescendingreversedandtwoselectors

data class Emp(val name: String, val dept: String, val age: Int)

fun probe(): String {
    val emps = listOf(Emp("bo", "ops", 30), Emp("al", "dev", 25), Emp("cy", "dev", 30), Emp("di", "ops", 25))
    val byDeptThenAge = emps.sortedWith(compareBy<Emp> { it.dept }.thenBy { it.age }).joinToString(",") { it.name }
    val byAgeDescThenName = emps.sortedWith(compareByDescending<Emp> { it.age }.thenBy { it.name }).joinToString(",") { it.name }
    val reversed = emps.sortedWith(compareBy<Emp> { it.name }.reversed()).joinToString(",") { it.name }
    val byTwo = emps.sortedWith(compareBy({ it.dept }, { it.name })).joinToString(",") { it.name }
    return byDeptThenAge + "|" + byAgeDescThenName + "|" + reversed + "|" + byTwo
}
