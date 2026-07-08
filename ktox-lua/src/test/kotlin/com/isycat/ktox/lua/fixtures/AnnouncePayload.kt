package com.isycat.ktox.lua.fixtures

/**
 * Test stand-in for a sibling-module data class WITH DEFAULT VALUES consumed from a jar (its lua
 * output ships in the jar, so the symbol index knows it): a call that names a late parameter and
 * skips defaulted ones (`AnnouncePayload("t", name = "n")`) must keep every argument in its
 * declared slot — Kotlin metadata supplies the parameter names and default-presence that plain
 * java reflection loses.
 */
data class AnnouncePayload(
    val token: String,
    val value: Int = 0,
    val value2: Int = 0,
    val name: String = "",
)
