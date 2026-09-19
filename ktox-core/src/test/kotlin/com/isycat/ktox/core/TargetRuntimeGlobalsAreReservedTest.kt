package com.isycat.ktox.core

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * ARCHITECTURE RATCHET: a name the emitted code reads as a FREE name is a name a local cannot carry.
 *
 * Emitted code calls its target's runtime in the middle of the user's own scope — Lua's `ipairs(xs)`, `type(v)`,
 * `error(__r, 0)`; JavaScript's `Math.trunc(x)`, `new Map(…)`; C++'s `ktox::`/`std::` — so a Kotlin local of that
 * name shadows the runtime the emitted line is calling. `val ipairs = 2` next to a plain `for (x in xs)` loaded and
 * then died on "attempt to call number"; `val std = 1` next to any C++ string hides the namespace.
 * [KotlinMetadata.RESERVED_LOCAL_NAMES] is how core keeps such a local out of every target's way.
 *
 * That set can only be right while it matches what the emitters actually write, and the emitters grow. So this reads
 * every `ktox-*` language module's own source, finds the target's runtime names inside the text it EMITS, and fails
 * when one of them is not reserved. Adding an emission that reaches for a new runtime name is fine; it just has to
 * bring the name with it.
 *
 * A module for a language this test has no runtime names for fails too: a new language declares what its emitted code
 * reads before it can be trusted not to shadow it.
 */
class TargetRuntimeGlobalsAreReservedTest {
    /** The ECMAScript globals, shared by the two modules whose target is a JavaScript VM. */
    private val ecmaScriptNames =
        setOf(
            "Array", "ArrayBuffer", "BigInt", "Boolean", "Date", "Error", "Function", "Infinity", "Intl",
            "JSON", "Map", "Math", "NaN", "Number", "Object", "Promise", "Proxy", "RangeError",
            "ReferenceError", "Reflect", "RegExp", "Set", "String", "Symbol", "SyntaxError", "TypeError",
            "WeakMap", "WeakSet", "decodeURI", "decodeURIComponent", "encodeURI", "encodeURIComponent",
            "globalThis", "isFinite", "isNaN", "parseFloat", "parseInt", "undefined",
        )

    /**
     * Each language module's target runtime names — the whole standard surface, not just what is emitted today, so
     * that reaching for a new one is caught the moment it is written rather than the first time a user names a local
     * after it.
     */
    private val runtimeNames: Map<String, Set<String>> =
        mapOf(
            // Lua 5.1's globals (the version Dota's VM speaks), library tables included.
            "ktox-lua" to
                setOf(
                    "_G", "_VERSION", "assert", "collectgarbage", "coroutine", "debug", "dofile", "error", "getfenv",
                    "getmetatable", "io", "ipairs", "load", "loadfile", "loadstring", "math", "module", "next", "os",
                    "package", "pairs", "pcall", "print", "rawequal", "rawget", "rawlen", "rawset", "require",
                    "select", "setfenv", "setmetatable", "string", "table", "tonumber", "tostring", "type", "unpack",
                    "xpcall",
                ),
            // The ECMAScript globals an emitter reaches for. Panorama's own globals ($, GameUI, …) are the HOST's
            // and are never emitted as free names: they arrive through declared bindings.
            "ktox-js" to ecmaScriptNames,
            // ktox-panorama writes layouts and stylesheets rather than statements, but its target IS the panorama
            // VM, so it is held to the same names: a snippet of script it grows later is caught here.
            "ktox-panorama" to ecmaScriptNames,
            // C++ has no globals to shadow, but a NAMESPACE name is looked up like any other: a local `std` or `ktox`
            // hides the one the emitted qualification means.
            "ktox-cpp" to setOf("ktox", "std"),
        )

    /** A name used as a call, a member read, or a C++ namespace qualification, inside emitted text. */
    private val usage = Regex("""(?<![\w$.])([A-Za-z_]\w*)\s*(?:\(|\.|::)""")

    /** A Kotlin string literal, escapes included, so only text the module WRITES is read. */
    private val stringLiteral = Regex(""""((?:[^"\\]|\\.)*)"""")

    private fun namesEmittedBy(module: File): Map<String, String> {
        val names = HashMap<String, String>()
        val src = File(module, "src/main/kotlin")
        val known = runtimeNames.getValue(module.name)
        src.walkTopDown().filter { it.isFile && it.extension == "kt" }.forEach { file ->
            val path = "${module.name}/${file.relativeTo(src).invariantSeparatorsPath}"
            file.readLines().forEachIndexed { index, line ->
                val trimmed = line.trimStart()
                // Prose is not emission: a KDoc example or a comment naming `type(` writes nothing.
                if (trimmed.startsWith("*") || trimmed.startsWith("/*") || trimmed.startsWith("//")) {
                    return@forEachIndexed
                }
                stringLiteral.findAll(line.substringBefore("//")).forEach { literal ->
                    usage.findAll(literal.groupValues[1]).forEach { use ->
                        val name = use.groupValues[1]
                        if (name in known) names.putIfAbsent(name, "$path:${index + 1}")
                    }
                }
            }
        }
        return names
    }

    /**
     * The ratchet above passes both when nothing is missing and when the scan reads nothing at all, so this pins
     * three names the emitters demonstrably write. If one of them goes, the scan is either broken or the emission
     * moved; either way someone looks rather than trusting a green vacuum.
     */
    @Test
    fun `the scan reads the text the emitters write`() {
        val byModule = LanguageModules.all().associate { it.name to namesEmittedBy(it).keys }
        assertTrue("ipairs" in byModule.getValue("ktox-lua"), "lua emits ipairs; found ${byModule["ktox-lua"]}")
        assertTrue("Math" in byModule.getValue("ktox-js"), "JS emits Math; found ${byModule["ktox-js"]}")
        assertTrue("std" in byModule.getValue("ktox-cpp"), "C++ emits std; found ${byModule["ktox-cpp"]}")
    }

    @Test
    fun `every runtime name the emitters write is a name core keeps locals off`() {
        val missing = mutableListOf<String>()
        for (module in LanguageModules.all()) {
            if (module.name !in runtimeNames) {
                fail(
                    "${module.name} is a language module this test has no runtime names for. Add its target's own " +
                        "global/namespace names to runtimeNames, so a local that would shadow the emitted code's " +
                        "reach into that runtime is renamed before it silently breaks.",
                )
            }
            for ((name, where) in namesEmittedBy(module)) {
                if (name !in KotlinMetadata.RESERVED_LOCAL_NAMES) {
                    missing.add("$name (emitted at $where)")
                }
            }
        }
        if (missing.isNotEmpty()) {
            fail(
                "The emitted code reads these target runtime names as free names, and a Kotlin local of the same " +
                    "name shadows them. Add each to KotlinMetadata.RESERVED_LOCAL_NAMES:\n" +
                    missing.sorted().joinToString("\n"),
            )
        }
    }
}
