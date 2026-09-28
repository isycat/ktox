package conformance.mapremove.removetakesakeyoutofthemapandanswerswhatitheld

fun probe(): String {
    val ages = mutableMapOf<String, Int>()
    ages["ada"] = 36
    ages["alan"] = 41
    ages["grace"] = 45
    val removed = ages.remove("alan")
    val missing = ages.remove("nobody")
    var order = ""
    for ((k, v) in ages) order = order + k + "=" + v + ","
    return "" + removed + "|" + missing + "|" + ages.size + "|" + ages.containsKey("alan") + "|" + order
}
