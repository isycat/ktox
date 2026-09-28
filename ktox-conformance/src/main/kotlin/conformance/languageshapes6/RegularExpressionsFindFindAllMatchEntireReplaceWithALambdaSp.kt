package conformance.languageshapes6.regularexpressionsfindfindallmatchentirereplacewithalambdasp

fun probe(): String {
    val re = Regex("([a-z]+)-(\\d+)")
    val m = re.find("item-42 and box-7")
    val all = re.findAll("item-42 and box-7").map { it.groupValues[2] }.toList()
    val whole = Regex("\\d+").matchEntire("123") != null
    val partial = Regex("\\d+").matchEntire("12a") == null
    val replaced = "a1b22c333".replace(Regex("\\d+")) { it.value.length.toString() }
    val parts = "one, two;three".split(Regex("[,;]\\s*"))
    val has = Regex("^b").containsMatchIn("box")
    return "" + m?.groupValues?.get(1) + m?.value + "|" + all + "|" + whole + partial + "|" + replaced + "|" + parts + "|" + has + Regex("x").matches("x") + "x1".matches(Regex("x\\d"))
}
