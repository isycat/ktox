package com.isycat.ktox.cpp

/**
 * THE String/Char overload table, shared by [JsStringOverloadParityTest] and its lua twin
 * (`ktox-lua`'s `StringSurfaceProbes.kt` carries the identical list — the two suites are separate
 * source sets, and the surface tests already duplicate their tables this way).
 *
 * Left: the Kotlin expression as SOURCE for the transpiler. Right: the SAME expression, evaluated by
 * the test JVM against the real stdlib. Writing it twice is what makes the right-hand side an
 * oracle instead of an assertion the author invented, and it is why every entry is a self-contained
 * expression over literals.
 *
 * The table is grouped by the DEFECT it pins. Groups (1) to (6) are the six from pocket2 KTOX-ISSUES #235; (7) is the
 * Last forms searching from the length where Kotlin searches from lastIndex.
 */
internal val STRING_SURFACE_PROBES: List<Pair<String, Any?>> =
    listOf(
        // ── (0) the surface that already worked — here so a fix cannot quietly cost it ─────────
        """"abc".length""" to "abc".length,
        """"abc"[1].toString()""" to "abc"[1].toString(),
        """"abc".uppercase()""" to "abc".uppercase(),
        """"ABC".lowercase()""" to "ABC".lowercase(),
        """"".isEmpty()""" to "".isEmpty(),
        """"  ".isBlank()""" to "  ".isBlank(),
        """"  a  ".trim()""" to "  a  ".trim(),
        """"a,b".split(",").joinToString("|")""" to "a,b".split(",").joinToString("|"),
        """"abcdef".substring(1, 3)""" to "abcdef".substring(1, 3),
        """"a_b".substringBefore("_")""" to "a_b".substringBefore("_"),
        """"a_b".substringAfter("_")""" to "a_b".substringAfter("_"),
        """"npc_x".removePrefix("npc_")""" to "npc_x".removePrefix("npc_"),
        """"5".toInt()""" to "5".toInt(),
        """"x".toIntOrNull()""" to "x".toIntOrNull(),
        """"1.5".toDouble()""" to "1.5".toDouble(),
        """"true".toBoolean()""" to "true".toBoolean(),
        """"ab".repeat(2)""" to "ab".repeat(2),
        """"7".padStart(3, '0')""" to "7".padStart(3, '0'),
        """"a\nb".lines().joinToString("|")""" to "a\nb".lines().joinToString("|"),
        """"abc".indexOf("b")""" to "abc".indexOf("b"),
        """"abc".startsWith("ab")""" to "abc".startsWith("ab"),
        """"abc".contains("b")""" to "abc".contains("b"),
        """"aXbX".replace("X", "-")""" to "aXbX".replace("X", "-"),
        """"abc".count()""" to "abc".count(),
        """"abc".toCharArray().size""" to "abc".toCharArray().size,
        """"a".commonPrefixWith("ab")""" to "a".commonPrefixWith("ab"),

        // ── (1) an ARGUMENT the emitters drop, or read in the wrong slot ──────────────────────
        // `trim('x')` emitted `.trim()` — the argument vanished and the answer was the receiver.
        """"xxaxx".trim('x')""" to "xxaxx".trim('x'),
        """"xxaxx".trim { it == 'x' }""" to "xxaxx".trim { it == 'x' },
        """"xxaxx".trimStart('x')""" to "xxaxx".trimStart('x'),
        """"xxaxx".trimEnd('x')""" to "xxaxx".trimEnd('x'),
        """"xxaxx".trimStart { it == 'x' }""" to "xxaxx".trimStart { it == 'x' },
        """"xxaxx".trimEnd { it == 'x' }""" to "xxaxx".trimEnd { it == 'x' },
        // `ignoreCase = true` became JS's search POSITION and lua's startIndex.
        """"aXbXc".indexOf("x", ignoreCase = true)""" to "aXbXc".indexOf("x", ignoreCase = true),
        """"aXbXc".lastIndexOf("x", ignoreCase = true)""" to "aXbXc".lastIndexOf("x", ignoreCase = true),
        """"abc".indexOf("b", 2)""" to "abc".indexOf("b", 2),
        """"abc".startsWith("AB", ignoreCase = true)""" to "abc".startsWith("AB", ignoreCase = true),
        """"abc".startsWith("bc", 1)""" to "abc".startsWith("bc", 1),
        """"abc".endsWith("BC", ignoreCase = true)""" to "abc".endsWith("BC", ignoreCase = true),
        """"abc".contains("B", ignoreCase = true)""" to "abc".contains("B", ignoreCase = true),
        """"aXbX".replace("x", "-", ignoreCase = true)""" to "aXbX".replace("x", "-", ignoreCase = true),
        // A vararg delimiter list read as a LIMIT, and a limit dropped or truncating.
        """"a1b2c".split("1", "2").joinToString("|")""" to "a1b2c".split("1", "2").joinToString("|"),
        """"a_b_c".split("_", limit = 2).joinToString("|")""" to "a_b_c".split("_", limit = 2).joinToString("|"),
        // A radix dropped: `parseInt("ff", 10)` is NaN.
        """"ff".toInt(16)""" to "ff".toInt(16),
        """"ff".toIntOrNull(16)""" to "ff".toIntOrNull(16),
        """"ff".toLong(16)""" to "ff".toLong(16),
        // Kotlin's Int parser answers null outside 32 bits; both targets answered the number.
        """"2147483648".toIntOrNull()""" to "2147483648".toIntOrNull(),
        """"abc".equals("ABC", ignoreCase = true)""" to "abc".equals("ABC", ignoreCase = true),
        """"abc".equals("abc")""" to "abc".equals("abc"),

        // ── (2) registered in core, implemented by neither emitter ────────────────────────────
        """"abc".compareTo("abd")""" to "abc".compareTo("abd"),
        """"abc".compareTo("ABC", ignoreCase = true)""" to "abc".compareTo("ABC", ignoreCase = true),
        """"abc".hashCode()""" to "abc".hashCode(),
        """"abcdef".subSequence(1, 3).toString()""" to "abcdef".subSequence(1, 3).toString(),
        """"a\nb".prependIndent("--")""" to "a\nb".prependIndent("--"),
        """"  a\n  b".replaceIndent("--")""" to "  a\n  b".replaceIndent("--"),
        """"".ifBlank { "z" }""" to "".ifBlank { "z" },
        """"".ifEmpty { "z" }""" to "".ifEmpty { "z" },
        """"abcdef".replaceRange(1, 3, "X")""" to "abcdef".replaceRange(1, 3, "X"),
        """"abcdef".removeRange(1, 3)""" to "abcdef".removeRange(1, 3),
        // LIVE IN POCKET2: AbilityKVUtil emits ktox_replaceFirstChar, which ktox-lib.lua never defined.
        """"abc".replaceFirstChar { it.uppercase() }""" to "abc".replaceFirstChar { it.uppercase() },
        """"abc".indexOfAny(listOf("c", "b"))""" to "abc".indexOfAny(listOf("c", "b")),
        """"abc".lastIndexOfAny(listOf("a", "b"))""" to "abc".lastIndexOfAny(listOf("a", "b")),
        """"12".toByteOrNull()""" to "12".toByteOrNull(),
        """"999".toByteOrNull()""" to "999".toByteOrNull(),
        """"12".toShortOrNull()""" to "12".toShortOrNull(),
        """"true".toBooleanStrict()""" to "true".toBooleanStrict(),
        """"yes".toBooleanStrictOrNull()""" to "yes".toBooleanStrictOrNull(),
        """"abc".toCharArray().concatToString()""" to "abc".toCharArray().concatToString(),
        """"abc".get(1).toString()""" to "abc".get(1).toString(),
        """"abc".indices.last""" to "abc".indices.last,
        """"abc".orEmpty()""" to "abc".orEmpty(),
        """"abc".plus(1)""" to "abc".plus(1),
        """"%d-%s".format(1, "x")""" to "%d-%s".format(1, "x"),

        // ── (3) the Regex overloads ──────────────────────────────────────────────────────────
        """"a.c".toRegex().matches("abc")""" to "a.c".toRegex().matches("abc"),
        """"abc".matches(Regex("a.c"))""" to "abc".matches(Regex("a.c")),
        """"abc".contains(Regex("b"))""" to "abc".contains(Regex("b")),
        """"a1b2".replace(Regex("[0-9]"), "#")""" to "a1b2".replace(Regex("[0-9]"), "#"),
        """"a1b2".replaceFirst(Regex("[0-9]"), "#")""" to "a1b2".replaceFirst(Regex("[0-9]"), "#"),
        """"a1b2c".split(Regex("[0-9]")).joinToString("|")""" to "a1b2c".split(Regex("[0-9]")).joinToString("|"),

        // ── (4) a collection op on a STRING receiver — and the shape it answers ───────────────
        // Kotlin's String overloads answer a String, not a list of one-char strings.
        """"a1b2".filter { it.isDigit() }""" to "a1b2".filter { it.isDigit() },
        """"a1b2".filterNot { it.isDigit() }""" to "a1b2".filterNot { it.isDigit() },
        """"ab".map { it.uppercase() }.joinToString("")""" to "ab".map { it.uppercase() }.joinToString(""),
        """"a1".any { it.isDigit() }""" to "a1".any { it.isDigit() },
        """"ab".all { it.isDigit() }""" to "ab".all { it.isDigit() },
        """"ab".none { it.isDigit() }""" to "ab".none { it.isDigit() },
        """"a1b".count { it.isDigit() }""" to "a1b".count { it.isDigit() },
        """"ab".sumOf { it.code }""" to "ab".sumOf { it.code },
        """"abc".maxOrNull().toString()""" to "abc".maxOrNull().toString(),
        """"abc".minOrNull().toString()""" to "abc".minOrNull().toString(),
        """"abc".toList().joinToString("|")""" to "abc".toList().joinToString("|"),
        """"abc".toSet().size""" to "abc".toSet().size,
        """"aab".groupBy { it }.size""" to "aab".groupBy { it }.size,
        """"abcdef".take(2)""" to "abcdef".take(2),
        """"abcdef".drop(2)""" to "abcdef".drop(2),
        """"abcdef".takeLast(2)""" to "abcdef".takeLast(2),
        """"abcdef".dropLast(2)""" to "abcdef".dropLast(2),
        // n == 0 is the trap: `slice(-0)` is the WHOLE string, not "".
        """"abcdef".takeLast(0)""" to "abcdef".takeLast(0),
        """"abcdef".dropLast(0)""" to "abcdef".dropLast(0),
        """"a1b".takeWhile { it.isLetter() }""" to "a1b".takeWhile { it.isLetter() },
        """"a1b".dropWhile { it.isLetter() }""" to "a1b".dropWhile { it.isLetter() },
        """"a1b".takeLastWhile { it.isLetter() }""" to "a1b".takeLastWhile { it.isLetter() },
        """"a1b".dropLastWhile { it.isLetter() }""" to "a1b".dropLastWhile { it.isLetter() },
        """"abcdef".chunked(2).joinToString("|")""" to "abcdef".chunked(2).joinToString("|"),
        """"abcd".windowed(2).joinToString("|")""" to "abcd".windowed(2).joinToString("|"),
        """"abcd".substring(1..2)""" to "abcd".substring(1..2),
        """"abcd".slice(1..2)""" to "abcd".slice(1..2),
        """"abc".reversed()""" to "abc".reversed(),
        """"abc".first().toString()""" to "abc".first().toString(),
        """"abc".last().toString()""" to "abc".last().toString(),
        """"a".single().toString()""" to "a".single().toString(),
        """"abc".firstOrNull()?.toString()""" to "abc".firstOrNull()?.toString(),
        """"".firstOrNull()?.toString()""" to "".firstOrNull()?.toString(),
        """"abc".getOrNull(9)?.toString()""" to "abc".getOrNull(9)?.toString(),
        """"abc".getOrElse(9) { 'z' }.toString()""" to "abc".getOrElse(9) { 'z' }.toString(),
        """"ab".zip("cd").size""" to "ab".zip("cd").size,
        """"abc".withIndex().count()""" to "abc".withIndex().count(),
        """"a1".toList().any { it.isDigit() }""" to "a1".toList().any { it.isDigit() },
        """"ab".toList().sumOf { it.code }""" to "ab".toList().sumOf { it.code },

        // ── (5) the Char family — unlowered even on a Char LITERAL ────────────────────────────
        """'1'.isDigit()""" to '1'.isDigit(),
        """'a'.code""" to 'a'.code,
        """'a'.uppercaseChar().toString()""" to 'a'.uppercaseChar().toString(),
        """"abc".first().code""" to "abc".first().code,
        """'7'.digitToInt()""" to '7'.digitToInt(),
        """'a'.isLetter()""" to 'a'.isLetter(),
        """'A'.isUpperCase()""" to 'A'.isUpperCase(),
        """' '.isWhitespace()""" to ' '.isWhitespace(),
        """'A'.lowercaseChar().toString()""" to 'A'.lowercaseChar().toString(),
        """7.digitToChar().toString()""" to 7.digitToChar().toString(),
        """'a'.isLetterOrDigit()""" to 'a'.isLetterOrDigit(),

        // ── (6) a Char ARGUMENT on a String receiver — its own overload, its own parameter NAME ──
        // Section (5) above is Char RECEIVERS, and that is why it missed these: Kotlin names the
        // parameter `char` where the String overload names it `prefix`/`suffix`/`other`, so an emitter
        // reading only the String names finds no argument at all. `"x".startsWith('.')` emitted
        // `startsWith("")` — true for EVERY input, from a transpile with nothing to report — and it
        // reached pocket2 as a panorama selector whose class filter matched every panel.
        // The FALSE cases are the ones that discriminate, and they are the reason this section is not
        // just the true cases: an empty affix makes `startsWith`/`endsWith`/`includes` answer TRUE, so
        // every affirmative probe passes against the bug and only a NEGATIVE one can see it.
        """"abc".startsWith('a')""" to "abc".startsWith('a'),
        """"abc".startsWith('b')""" to "abc".startsWith('b'),
        """"abc".endsWith('c')""" to "abc".endsWith('c'),
        """"abc".endsWith('b')""" to "abc".endsWith('b'),
        """"abc".contains('b')""" to "abc".contains('b'),
        """"abc".contains('z')""" to "abc".contains('z'),
        """"abc".startsWith('A', ignoreCase = true)""" to "abc".startsWith('A', ignoreCase = true),
        """"abc".startsWith('Z', ignoreCase = true)""" to "abc".startsWith('Z', ignoreCase = true),
        """"abc".endsWith('C', ignoreCase = true)""" to "abc".endsWith('C', ignoreCase = true),
        """"abc".endsWith('Z', ignoreCase = true)""" to "abc".endsWith('Z', ignoreCase = true),
        """"abc".contains('B', ignoreCase = true)""" to "abc".contains('B', ignoreCase = true),
        """"abc".contains('Z', ignoreCase = true)""" to "abc".contains('Z', ignoreCase = true),
        """"abc".indexOf('b')""" to "abc".indexOf('b'),
        """"abcb".lastIndexOf('b')""" to "abcb".lastIndexOf('b'),
        """"abc".indexOf('b', 2)""" to "abc".indexOf('b', 2),
        """"aXbXc".indexOf('x', ignoreCase = true)""" to "aXbXc".indexOf('x', ignoreCase = true),
        """"aXbX".replace('X', '-')""" to "aXbX".replace('X', '-'),
        """"a.b".split('.').joinToString("|")""" to "a.b".split('.').joinToString("|"),
        """"a1b2c".split('1', '2').joinToString("|")""" to "a1b2c".split('1', '2').joinToString("|"),
        """"a_b".substringBefore('_')""" to "a_b".substringBefore('_'),
        """"a_b".substringAfter('_')""" to "a_b".substringAfter('_'),
        """"a_b_c".substringBeforeLast('_')""" to "a_b_c".substringBeforeLast('_'),
        """"a_b_c".substringAfterLast('_')""" to "a_b_c".substringAfterLast('_'),

        // ── (7) the Last forms search back from lastIndex, not from the length ──────────────────
        // Kotlin's lastIndexOf starts at length - 1, so an empty delimiter last occurs there, and not at all in an empty
        // receiver. Searching from the length, `"abc".substringBeforeLast("")` answered "abc" where Kotlin answers "ab".
        """"abc".substringBeforeLast("")""" to "abc".substringBeforeLast(""),
        """"abc".substringAfterLast("")""" to "abc".substringAfterLast(""),
        """"".substringBeforeLast("", "none")""" to "".substringBeforeLast("", "none"),
        """"".substringAfterLast("", "none")""" to "".substringAfterLast("", "none"),
    )
