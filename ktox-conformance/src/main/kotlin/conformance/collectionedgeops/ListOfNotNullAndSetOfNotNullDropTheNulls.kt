package conformance.collectionedgeops.listofnotnullandsetofnotnulldropthenulls

fun probe(): String {
    val maybe: Int? = null
    val sure: Int? = 5
    return listOfNotNull(1, null, 3).joinToString(",") + "|" + listOfNotNull(maybe, sure).joinToString(",") + "|" +
        setOfNotNull(1, null, 1, 3).joinToString(",") + "|" + listOfNotNull("a", null).joinToString(",")
}
