package com.isycat.ktox.lua.probe

class Matcher2(val needle: String) {
    infix fun matches(hay: String): Boolean = hay.contains(needle)
}

fun caseInfixMemberStdlibName(): String =
    "${Matcher2("ell") matches "hello"}/${Matcher2("zz") matches "hello"}"

fun caseNonInfixMemberStdlibName(): String = Matcher2("ell").matches("hello").toString()

