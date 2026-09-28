package conformance.mapmissingkey.elvisnotnullandsafecallreadthroughamap

fun probe(): String {
    val ages = mutableMapOf<String, Int>()
    ages["ada"] = 36
    val fallback = ages["alan"] ?: 0
    val sure = ages["ada"]!!
    val doubled = ages["ada"]?.let { it * 2 }
    val none = ages["alan"]?.let { it * 2 }
    return "" + fallback + "|" + sure + "|" + doubled + "|" + none
}
