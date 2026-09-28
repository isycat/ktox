package conformance.mapmissingkey.writingthroughamapstillputs

fun probe(): String {
    val ages = mutableMapOf<String, Int>()
    ages["ada"] = 36
    ages["ada"] = ages["ada"]!! + 1
    ages["alan"] = 41
    return "" + ages.size + "|" + ages["ada"] + "|" + ages["alan"]
}
