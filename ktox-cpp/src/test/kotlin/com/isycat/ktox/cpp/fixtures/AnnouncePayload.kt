package com.isycat.ktox.cpp.fixtures

/**
 * Test stand-in for a sibling-module data class WITH DEFAULT VALUES consumed from a jar (its C++
 * header ships in the jar, so the symbol index knows it). Its true default values are NOT in source,
 * so a skipped interior slot cannot be materialized — the C++ call site must value-initialize (`{}`)
 * rather than render the classpath mock's synthetic `null` (which would emit `std::nullopt`).
 */
data class AnnouncePayload(
    val token: String,
    val value: Int = 0,
    val value2: Int = 0,
    val name: String = "",
)
