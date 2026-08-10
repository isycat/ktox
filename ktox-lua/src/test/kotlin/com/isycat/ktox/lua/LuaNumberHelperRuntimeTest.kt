package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import kotlin.math.absoluteValue
import kotlin.math.atan2
import kotlin.math.log10
import kotlin.math.round
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The RUNTIME contract of the NUMERIC helpers in ktox-lib.lua and ktox_math.lua, EXECUTED under LuaJ,
 * with every expected value produced by calling the REAL Kotlin stdlib in this test JVM.
 *
 * Every case here answered something other than Kotlin's answer before the fix, and none of them
 * raised — which is the whole argument for executing rather than asserting on emission:
 *  - `%` was lua's FLOORED operator where Kotlin's `rem` is TRUNCATED, so `-7 % 3` answered 2 (Kotlin
 *    -1) and `7 % -3` answered -2 (Kotlin 1). Lua's floored `%` IS Kotlin's `mod`, so the two were
 *    exactly swapped.
 *  - `ktox_toInt` was the STRING parser (`tonumber` + `math.floor`) serving a NUMERIC receiver too, so
 *    `(-3.7).toInt()` answered -4 where Kotlin truncates toward zero to -3. Only the negative half was
 *    wrong, so every positive test passed and it shipped.
 *  - `ktox_math.log10`/`atan2` used the Lua 5.2+/5.3 two-argument `math.log`/`math.atan`. The declared
 *    default target is LUA_5_1, where the extra argument is IGNORED — no error, just ln instead of
 *    log10, and an atan2 correct only in the first quadrant.
 *  - `ktox_math.round` was `math.floor(x + 0.5)` and `roundToInt` was an ALIAS of it. Kotlin's `round`
 *    is ties-to-EVEN and `roundToInt` is ties-toward-+infinity; the two contracts must not share an
 *    implementation.
 *  - the bit ops normalised with `n % 0x100000000` and returned the UNSIGNED 32-bit value, where
 *    Kotlin's Int versions are signed — and the sibling INFIX path (`bit.band`) already answered
 *    signed, so the two disagreed with each other.
 */
class LuaNumberHelperRuntimeTest {
    private fun eval(expr: String): String {
        val globals = JsePlatform.standardGlobals()
        for (name in listOf("/ktox-lib.lua", "/ktox_math.lua")) {
            val res = checkNotNull(javaClass.getResource(name)) { "$name not on classpath" }
            globals.load(res.readText(), name).call()
        }
        // LuaJ's `tostring` of a double prints only ~7 significant decimals, which would hide a real
        // divergence in the low digits of an atan2 or a log — so a non-integral number is formatted
        // with the full %.17g instead.
        val script =
            "local v = ($expr)\n" +
                "if type(v) == \"number\" and (v ~= v or v ~= math.floor(v)) then return string.format(\"%.17g\", v) end\n" +
                "return tostring(v)"
        return globals.load(script, "number-helper-check.lua").call().tojstring()
    }

    /**
     * The `tostring` of whatever [expr] RAISED, or "NO THROW: <value>".
     *
     * A ktox typed exception is a TABLE, and LuaJ's own LuaError message for a table error is
     * `file:line table: <addr>` — the type name never reaches the JVM side. So the pcall and the
     * `tostring` both have to happen in lua, where the exception metatable's `__tostring` renders
     * "TypeName: message".
     */
    private fun raised(expr: String): String {
        val globals = JsePlatform.standardGlobals()
        for (name in listOf("/ktox-lib.lua", "/ktox_math.lua")) {
            val res = checkNotNull(javaClass.getResource(name)) { "$name not on classpath" }
            globals.load(res.readText(), name).call()
        }
        val script =
            "local ok, err = pcall(function() return $expr end)\n" +
                "if ok then return \"NO THROW: \" .. tostring(err) end\n" +
                "return tostring(err)"
        return globals.load(script, "number-throw-check.lua").call().tojstring()
    }

    private fun assertRaises(
        expr: String,
        type: String,
    ) {
        val got = raised(expr)
        assertEquals(true, got.contains(type), "$expr must raise $type as Kotlin does — got $got")
    }

    /** How Kotlin's answer reads once lua has `tostring`ed it. */
    private fun expected(v: Any?): String =
        when (v) {
            null -> "nil"
            is Double ->
                when {
                    v.isNaN() -> "NaN"
                    v == Math.floor(v) && !v.isInfinite() -> v.toInt().toString()
                    else -> v.toString()
                }
            else -> v.toString()
        }

    /** LuaJ prints a NaN as "nan" and the JVM as "NaN"; the VALUE is what is under test. */
    private fun normalize(s: String): String = if (s.equals("nan", ignoreCase = true)) "nan" else s

    private fun check(cases: List<Triple<String, String, Any?>>) {
        for ((label, expr, kotlinAnswer) in cases) {
            val want = normalize(expected(kotlinAnswer))
            val got = normalize(eval(expr))
            // A FLOAT result is under test for its VALUE, not for how a runtime spells it — LuaJ
            // prints some integral doubles as "3.0" and others as "2". Compare numerically when both
            // sides are numbers, and textually otherwise (nil, booleans, strings).
            val wantNum = want.toDoubleOrNull()
            val gotNum = got.toDoubleOrNull()
            if (wantNum != null && gotNum != null) {
                val tolerance = 1e-12 * maxOf(1.0, Math.abs(wantNum))
                assertEquals(
                    true,
                    Math.abs(wantNum - gotNum) <= tolerance,
                    "$label: `$expr` must answer what Kotlin answers — wanted $want, got $got",
                )
            } else {
                assertEquals(want, got, "$label: `$expr` must answer what Kotlin answers")
            }
        }
    }

    @Test
    fun `rem is TRUNCATED like Kotlin, not lua's floored percent`() {
        check(
            listOf(
                Triple("both positive", "ktox_rem(7, 3)", 7 % 3),
                // The two that lua's native `%` gets wrong — and gets wrong SILENTLY.
                Triple("negative dividend", "ktox_rem(-7, 3)", -7 % 3),
                Triple("negative divisor", "ktox_rem(7, -3)", 7 % -3),
                Triple("both negative", "ktox_rem(-7, -3)", -7 % -3),
                Triple("exact", "ktox_rem(6, 3)", 6 % 3),
                // Kotlin's Double rem is truncated too, so ONE helper serves both.
                Triple("double", "ktox_rem(-7.5, 3.0)", -7.5 % 3.0),
            ),
        )
    }

    @Test
    fun `mod is FLOORED like Kotlin's mod — the sign lua's percent already had`() {
        check(
            listOf(
                Triple("negative dividend", "ktox_mod(-7, 3)", (-7).mod(3)),
                Triple("negative divisor", "ktox_mod(7, -3)", 7.mod(-3)),
                Triple("both positive", "ktox_mod(7, 3)", 7.mod(3)),
            ),
        )
    }

    @Test
    fun `dividing by zero throws instead of answering infinity`() {
        for (expr in listOf("ktox_idiv(1, 0)", "ktox_rem(1, 0)")) {
            assertRaises(expr, "ArithmeticException")
        }
    }

    @Test
    fun `toInt on a NUMBER truncates toward zero and clamps to the Int range`() {
        check(
            listOf(
                Triple("negative fraction", "ktox_toInt(-3.7)", (-3.7).toInt()),
                Triple("negative half", "ktox_toInt(-0.5)", (-0.5).toInt()),
                Triple("positive fraction", "ktox_toInt(3.7)", 3.7.toInt()),
                Triple("exact", "ktox_toInt(4.0)", 4.0.toInt()),
                Triple("above range", "ktox_toInt(3e9)", 3e9.toInt()),
                Triple("below range", "ktox_toInt(-3e9)", (-3e9).toInt()),
                Triple("NaN", "ktox_toInt(0/0)", Double.NaN.toInt()),
                // A legitimate STRING parse still works — one helper, two receiver kinds.
                Triple("string", """ktox_toInt("42")""", "42".toInt()),
                Triple("negative string", """ktox_toInt("-42")""", "-42".toInt()),
            ),
        )
    }

    @Test
    fun `the string parsers accept exactly what Kotlin's parsers accept`() {
        check(
            listOf(
                // `tonumber` accepted every one of these; Kotlin's Int parser accepts none.
                Triple("fraction", """ktox_toIntOrNull("1.5")""", "1.5".toIntOrNull()),
                Triple("hex", """ktox_toIntOrNull("0x10")""", "0x10".toIntOrNull()),
                Triple("exponent", """ktox_toIntOrNull("1e3")""", "1e3".toIntOrNull()),
                Triple("leading space", """ktox_toIntOrNull(" 12")""", " 12".toIntOrNull()),
                Triple("overflow", """ktox_toIntOrNull("2147483648")""", "2147483648".toIntOrNull()),
                Triple("plain", """ktox_toIntOrNull("12")""", "12".toIntOrNull()),
                Triple("signed", """ktox_toIntOrNull("-12")""", "-12".toIntOrNull()),
                Triple("empty", """ktox_toIntOrNull("")""", "".toIntOrNull()),
                // Radix was DROPPED entirely.
                Triple("radix 16", """ktox_toIntOrNull("ff", 16)""", "ff".toIntOrNull(16)),
                Triple("radix 2", """ktox_toIntOrNull("1011", 2)""", "1011".toIntOrNull(2)),
                Triple("radix mismatch", """ktox_toIntOrNull("ff", 10)""", "ff".toIntOrNull(10)),
                Triple("double hex", """ktox_toDoubleOrNull("0x10")""", "0x10".toDoubleOrNull()),
                Triple("double blank", """ktox_toDoubleOrNull("   ")""", "   ".toDoubleOrNull()),
                Triple("double exponent", """ktox_toDoubleOrNull("1e3")""", "1e3".toDoubleOrNull()),
                Triple("double plain", """ktox_toDoubleOrNull("1.5")""", "1.5".toDoubleOrNull()),
            ),
        )
    }

    @Test
    fun `toInt on a fractional string throws as Kotlin's parser does`() {
        assertRaises("""ktox_toInt("3.7")""", "NumberFormatException")
    }

    @Test
    fun `log10 and atan2 do not rely on the Lua 5_2 two-argument forms`() {
        check(
            listOf(
                Triple("log10 100", "ktox_math.log10(100)", log10(100.0)),
                Triple("log10 1000", "ktox_math.log10(1000)", log10(1000.0)),
                // atan2 was correct only in the FIRST quadrant, so a smoke test passed.
                Triple("atan2 third quadrant", "ktox_math.atan2(-1, -1)", atan2(-1.0, -1.0)),
                Triple("atan2 second quadrant", "ktox_math.atan2(1, -1)", atan2(1.0, -1.0)),
                Triple("atan2 pi", "ktox_math.atan2(0, -1)", atan2(0.0, -1.0)),
                Triple("atan2 first quadrant", "ktox_math.atan2(1, 1)", atan2(1.0, 1.0)),
                Triple("atan two-arg form", "ktox_math.atan(1, -1)", atan2(1.0, -1.0)),
            ),
        )
    }

    @Test
    fun `round ties to EVEN and roundToInt ties toward positive infinity`() {
        check(
            // These six values are exactly where the two Kotlin contracts disagree — and where the
            // single shared `math.floor(x + 0.5)` body was wrong for one or the other.
            listOf(
                Triple("round 2.5", "ktox_math.round(2.5)", round(2.5)),
                Triple("round 1.5", "ktox_math.round(1.5)", round(1.5)),
                Triple("round -1.5", "ktox_math.round(-1.5)", round(-1.5)),
                Triple("round -2.5", "ktox_math.round(-2.5)", round(-2.5)),
                Triple("round 0.5", "ktox_math.round(0.5)", round(0.5)),
                Triple("round 2.4", "ktox_math.round(2.4)", round(2.4)),
                Triple("round -2.6", "ktox_math.round(-2.6)", round(-2.6)),
                Triple("roundToInt 2.5", "ktox_math.roundToInt(2.5)", 2.5.roundToInt()),
                Triple("roundToInt -2.5", "ktox_math.roundToInt(-2.5)", (-2.5).roundToInt()),
                Triple("roundToInt 1.5", "ktox_math.roundToInt(1.5)", 1.5.roundToInt()),
                Triple("roundToInt -1.5", "ktox_math.roundToInt(-1.5)", (-1.5).roundToInt()),
                Triple("roundToInt 0.5", "ktox_math.roundToInt(0.5)", 0.5.roundToInt()),
            ),
        )
    }

    @Test
    fun `roundToInt saturates on the infinities and rejects NaN like Kotlin`() {
        check(
            listOf(
                Triple("+inf", "ktox_math.roundToInt(math.huge)", Double.POSITIVE_INFINITY.roundToInt()),
                Triple("-inf", "ktox_math.roundToInt(-math.huge)", Double.NEGATIVE_INFINITY.roundToInt()),
            ),
        )
        assertRaises("ktox_math.roundToInt(0/0)", "IllegalArgumentException")
    }

    @Test
    fun `sign propagates NaN and preserves negative zero`() {
        assertEquals("nan", normalize(eval("ktox_math.sign(0/0)")), "sign(NaN) is NaN in Kotlin, not 0")
        check(
            listOf(
                Triple("positive", "ktox_math.sign(3.5)", sign(3.5)),
                Triple("negative", "ktox_math.sign(-3.5)", sign(-3.5)),
                Triple("zero", "ktox_math.sign(0.0)", sign(0.0)),
            ),
        )
    }

    @Test
    fun `the value-returning bit ops answer a SIGNED Int like Kotlin`() {
        check(
            listOf(
                Triple("takeHighestOneBit(-1)", "ktox_math.takeHighestOneBit(-1)", (-1).takeHighestOneBit()),
                Triple("takeLowestOneBit min", "ktox_math.takeLowestOneBit(-2147483648)", Int.MIN_VALUE.takeLowestOneBit()),
                Triple("rotateLeft(-1, 1)", "ktox_math.rotateLeft(-1, 1)", (-1).rotateLeft(1)),
                Triple("rotateRight(-1, 1)", "ktox_math.rotateRight(-1, 1)", (-1).rotateRight(1)),
                // The positive cases were always right; they must stay right.
                Triple("takeHighestOneBit(9)", "ktox_math.takeHighestOneBit(9)", 9.takeHighestOneBit()),
                Triple("takeLowestOneBit(12)", "ktox_math.takeLowestOneBit(12)", 12.takeLowestOneBit()),
                Triple("rotateLeft(1, 1)", "ktox_math.rotateLeft(1, 1)", 1.rotateLeft(1)),
                // The count-returning members were never affected and must not regress.
                Triple("countOneBits(-1)", "ktox_math.countOneBits(-1)", (-1).countOneBits()),
            ),
        )
    }

    @Test
    fun `the NaN and infinity predicates exist and answer what Kotlin answers`() {
        check(
            listOf(
                Triple("isNaN yes", "ktox_isNaN(0/0)", Double.NaN.isNaN()),
                Triple("isNaN no", "ktox_isNaN(1.0)", 1.0.isNaN()),
                Triple("isInfinite yes", "ktox_isInfinite(math.huge)", Double.POSITIVE_INFINITY.isInfinite()),
                Triple("isInfinite negative", "ktox_isInfinite(-math.huge)", Double.NEGATIVE_INFINITY.isInfinite()),
                Triple("isInfinite no", "ktox_isInfinite(1.0)", 1.0.isInfinite()),
                Triple("isFinite yes", "ktox_isFinite(1.0)", 1.0.isFinite()),
                Triple("isFinite NaN", "ktox_isFinite(0/0)", Double.NaN.isFinite()),
                Triple("isFinite inf", "ktox_isFinite(math.huge)", Double.POSITIVE_INFINITY.isFinite()),
            ),
        )
    }

    @Test
    fun `the narrowing conversions sign-extend like Kotlin's`() {
        check(
            listOf(
                Triple("toShort in range", "ktox_toShort(300)", 300.toShort()),
                Triple("toShort wraps", "ktox_toShort(40000)", 40000.toShort()),
                Triple("toShort negative", "ktox_toShort(-40000)", (-40000).toShort()),
                Triple("toByte in range", "ktox_toByte(100)", 100.toByte()),
                Triple("toByte wraps", "ktox_toByte(200)", 200.toByte()),
                Triple("toByte negative", "ktox_toByte(-200)", (-200).toByte()),
                Triple("compareTo less", "ktox_compareToNum(1, 3)", 1.compareTo(3).sign),
                Triple("compareTo more", "ktox_compareToNum(3, 1)", 3.compareTo(1).sign),
                Triple("compareTo equal", "ktox_compareToNum(3, 3)", 3.compareTo(3).sign),
            ),
        )
    }

    @Test
    fun `absoluteValue and the ulp family are reachable as helpers`() {
        check(
            listOf(
                Triple("abs", "ktox_math.abs(-3.5)", (-3.5).absoluteValue),
                Triple("ulp of 0", "ktox_math.ulp(0.0) > 0", true),
                Triple("nextUp is greater", "ktox_math.nextUp(1.0) > 1.0", true),
                Triple("nextDown is less", "ktox_math.nextDown(1.0) < 1.0", true),
            ),
        )
    }
}
