-- ktox_math.lua
-- Lua runtime support for kotlin.math transpilation.
-- Wraps Lua's built-in math library and fills in any gaps between
-- Kotlin's kotlin.math API and what Lua provides natively.
--
-- All functions are exposed as fields of the ktox_math table so that
-- transpiled calls like `ktox_math.sqrt(x)` work correctly.

if _G.ktox_math_loaded then return end
_G.ktox_math_loaded = true

ktox_math = {}

-- -------------------------------------------------------------------------
-- Version-portable primitives
-- -------------------------------------------------------------------------
-- The declared default target is LuaVersion.LUA_5_1 (LuaJIT + LuaBitOp). `math.log(x, base)` and
-- `math.atan(y, x)` are 5.2+/5.3 APIs: on 5.1 the extra argument is silently IGNORED, so log10
-- answered ln and atan2 was correct only in the FIRST QUADRANT — no error, just the wrong number.
-- 5.1 has math.log10/math.atan2, which 5.3 removed, so each primitive is bound ONCE here from
-- whichever spelling the host runtime actually provides.
-- Each fallback is expressed in ONE-argument primitives only. Reaching for the two-argument
-- `math.log`/`math.atan` as the fallback is what the bug was: LuaJ (and 5.1, and LuaJIT) accept the
-- call and IGNORE the second argument, so the "fallback" silently answered ln and a first-quadrant
-- atan. A division and an explicit quadrant test cannot be silently ignored by any version.
local _log10 = math.log10 or function(x) return math.log(x) / math.log(10) end
local _atan2 =
    math.atan2 or function(y, x)
        if x > 0 then return math.atan(y / x) end
        if x < 0 then
            if y >= 0 then return math.atan(y / x) + math.pi end
            return math.atan(y / x) - math.pi
        end
        if y > 0 then return math.pi / 2 end
        if y < 0 then return -math.pi / 2 end
        return 0
    end

-- Kotlin's Int bit ops answer a SIGNED Int. The 32-bit normalisation the value-returning bit ops do
-- (`n % 0x100000000`) produces the UNSIGNED value, so every negative input came back as a large
-- positive number — and the sibling INFIX path (`a and b` → bit.band) already answered signed, so the
-- two paths disagreed with each other. The arithmetic is exact in a double for every 32-bit value.
local function _signed32(n)
    if n >= 2147483648 then return n - 4294967296 end
    return n
end

-- -------------------------------------------------------------------------
-- Basic arithmetic / rounding
-- -------------------------------------------------------------------------

-- abs: absolute value.
function ktox_math.abs(x)
    if type(x) ~= "number" then error("kotlin.math.abs: expected number, got " .. type(x)) end
    return math.abs(x)
end

-- ceil: smallest integer >= x.
function ktox_math.ceil(x)
    if type(x) ~= "number" then error("kotlin.math.ceil: expected number, got " .. type(x)) end
    return math.ceil(x)
end

-- floor: largest integer <= x.
function ktox_math.floor(x)
    if type(x) ~= "number" then error("kotlin.math.floor: expected number, got " .. type(x)) end
    return math.floor(x)
end

-- round: Kotlin's `kotlin.math.round` is Math.rint — TIES TO EVEN. round(2.5) is 2.0, round(1.5) is
-- 2.0, round(-2.5) is -2.0. The old body was `math.floor(x + 0.5)` under a comment claiming "0.5
-- rounds away from zero, matching Kotlin", which is wrong on both counts.
--
-- Kotlin's `roundToInt` is a DIFFERENT contract (ties toward +infinity), and `roundToInt` used to be
-- an ALIAS of this function — so one of the two was always wrong. They are separate now.
--
-- Residual, deliberately not chased: Kotlin's round(-0.5) is -0.0 and this answers 0.0.
function ktox_math.round(x)
    if type(x) ~= "number" then error("kotlin.math.round: expected number, got " .. type(x)) end
    if x ~= x or x == math.huge or x == -math.huge then return x end
    local f = math.floor(x)
    local d = x - f
    if d < 0.5 then return f end
    if d > 0.5 then return f + 1 end
    -- Exactly a tie: keep the EVEN neighbour.
    if f % 2 == 0 then return f end
    return f + 1
end

-- roundToInt / roundToLong: ties toward +INFINITY (2.5 → 3, -2.5 → -2), which `math.floor(x + 0.5)`
-- gives exactly. Kotlin additionally THROWS on NaN and SATURATES on the infinities, where the old
-- body passed NaN straight through to poison whatever consumed it.
function ktox_math.roundToInt(x)
    if type(x) ~= "number" then error("kotlin.math.roundToInt: expected number, got " .. type(x)) end
    if x ~= x then
        ktox_throw("IllegalArgumentException", "Cannot round NaN value.")
    end
    if x >= 2147483647 then return 2147483647 end
    if x <= -2147483648 then return -2147483648 end
    return math.floor(x + 0.5)
end

-- roundToLong: the same, without the 32-bit clamp.
function ktox_math.roundToLong(x)
    if type(x) ~= "number" then error("kotlin.math.roundToLong: expected number, got " .. type(x)) end
    if x ~= x then
        ktox_throw("IllegalArgumentException", "Cannot round NaN value.")
    end
    if x == math.huge or x == -math.huge then return x end
    return math.floor(x + 0.5)
end

-- truncate: truncates towards zero.
function ktox_math.truncate(x)
    if type(x) ~= "number" then error("kotlin.math.truncate: expected number, got " .. type(x)) end
    return x >= 0 and math.floor(x) or math.ceil(x)
end

-- sign: returns -1, 0, or 1.
function ktox_math.sign(x)
    if type(x) ~= "number" then error("kotlin.math.sign: expected number, got " .. type(x)) end
    -- Kotlin's sign(NaN) is NaN and sign(-0.0) is -0.0. The old `else return 0.0` collapsed both to
    -- 0, so a NaN guard downstream never fired and the sign of a negative zero was lost. Returning
    -- `x` itself in the zero case is what carries -0.0 through.
    if x ~= x then return x end
    if x > 0 then return 1.0 end
    if x < 0 then return -1.0 end
    return x
end

-- signInt: `Int.sign` answers an Int in Kotlin, and ktox_math.sign answers 1.0/-1.0 — which prints
-- as "1.0" on a Lua 5.3 host where the Kotlin original prints "1".
function ktox_math.signInt(x)
    if type(x) ~= "number" then error("Int.sign: expected number, got " .. type(x)) end
    if x > 0 then return 1 end
    if x < 0 then return -1 end
    return 0
end

-- -------------------------------------------------------------------------
-- Min / max / clamp
-- -------------------------------------------------------------------------

-- Variadic so they serve both kotlin.math.max/min(a, b) AND the scalar maxOf/minOf(a, b, c, …).
function ktox_math.max(...)
    local n = select("#", ...)
    if n == 0 then error("kotlin.math.max/maxOf: requires at least one argument") end
    for i = 1, n do
        local v = select(i, ...)
        if type(v) ~= "number" then error("kotlin.math.max/maxOf: expected number, got " .. type(v)) end
    end
    return math.max(...)
end

function ktox_math.min(...)
    local n = select("#", ...)
    if n == 0 then error("kotlin.math.min/minOf: requires at least one argument") end
    for i = 1, n do
        local v = select(i, ...)
        if type(v) ~= "number" then error("kotlin.math.min/minOf: expected number, got " .. type(v)) end
    end
    return math.min(...)
end

-- Kotlin x.coerceIn(lo, hi) — clamp value into [lo, hi].
function ktox_math.clamp(v, lo, hi)
    if type(v) ~= "number" then error("kotlin.coerceIn: expected number value, got " .. type(v)) end
    if type(lo) ~= "number" or type(hi) ~= "number" then error("kotlin.coerceIn: expected number bounds") end
    if v < lo then return lo end
    if v > hi then return hi end
    return v
end

-- -------------------------------------------------------------------------
-- Power / square root
-- -------------------------------------------------------------------------

function ktox_math.sqrt(x)
    if type(x) ~= "number" then error("kotlin.math.sqrt: expected number, got " .. type(x)) end
    return math.sqrt(x)
end

-- pow: x raised to the power y.
function ktox_math.pow(x, y)
    if type(x) ~= "number" then error("kotlin.math.pow: expected number for x, got " .. type(x)) end
    if type(y) ~= "number" then error("kotlin.math.pow: expected number for y, got " .. type(y)) end
    return x ^ y
end

-- hypot: sqrt(x^2 + y^2).
function ktox_math.hypot(x, y)
    if type(x) ~= "number" then error("kotlin.math.hypot: expected number for x, got " .. type(x)) end
    if type(y) ~= "number" then error("kotlin.math.hypot: expected number for y, got " .. type(y)) end
    return math.sqrt(x * x + y * y)
end

-- -------------------------------------------------------------------------
-- Exponential / logarithm
-- -------------------------------------------------------------------------

function ktox_math.exp(x)
    if type(x) ~= "number" then error("kotlin.math.exp: expected number, got " .. type(x)) end
    return math.exp(x)
end

-- expm1: exp(x) - 1, accurate for small x.
function ktox_math.expm1(x)
    if type(x) ~= "number" then error("kotlin.math.expm1: expected number, got " .. type(x)) end
    -- Use math.exp for all values; Lua does not have a dedicated expm1.
    return math.exp(x) - 1
end

-- ln: natural logarithm.
function ktox_math.ln(x)
    if type(x) ~= "number" then error("kotlin.math.ln: expected number, got " .. type(x)) end
    return math.log(x)
end

-- log: logarithm with optional base (defaults to natural log).
function ktox_math.log(x, base)
    if type(x) ~= "number" then error("kotlin.math.log: expected number for x, got " .. type(x)) end
    if base == nil then return math.log(x) end
    if type(base) ~= "number" then error("kotlin.math.log: expected number for base, got " .. type(base)) end
    -- Kotlin's: NaN for a base that is not positive or is one (ln 1 is 0, and x / 0 answered an infinity).
    if base <= 0 or base == 1 then return 0 / 0 end
    return math.log(x) / math.log(base)
end

-- log2: base-2 logarithm.
function ktox_math.log2(x)
    if type(x) ~= "number" then error("kotlin.math.log2: expected number, got " .. type(x)) end
    return math.log(x) / math.log(2)
end

-- log10: base-10 logarithm.
function ktox_math.log10(x)
    if type(x) ~= "number" then error("kotlin.math.log10: expected number, got " .. type(x)) end
    return _log10(x)
end

-- ln1p: ln(1 + x), accurate for small x.
function ktox_math.ln1p(x)
    if type(x) ~= "number" then error("kotlin.math.ln1p: expected number, got " .. type(x)) end
    return math.log(1 + x)
end

-- -------------------------------------------------------------------------
-- Trigonometry
-- -------------------------------------------------------------------------

function ktox_math.sin(x)
    if type(x) ~= "number" then error("kotlin.math.sin: expected number, got " .. type(x)) end
    return math.sin(x)
end

function ktox_math.cos(x)
    if type(x) ~= "number" then error("kotlin.math.cos: expected number, got " .. type(x)) end
    return math.cos(x)
end

function ktox_math.tan(x)
    if type(x) ~= "number" then error("kotlin.math.tan: expected number, got " .. type(x)) end
    return math.tan(x)
end

function ktox_math.asin(x)
    if type(x) ~= "number" then error("kotlin.math.asin: expected number, got " .. type(x)) end
    return math.asin(x)
end

function ktox_math.acos(x)
    if type(x) ~= "number" then error("kotlin.math.acos: expected number, got " .. type(x)) end
    return math.acos(x)
end

-- atan: arc tangent. Supports atan(y) and atan(y, x) (Kotlin's atan2-style).
function ktox_math.atan(y, x)
    if type(y) ~= "number" then error("kotlin.math.atan: expected number for y, got " .. type(y)) end
    if x == nil then return math.atan(y) end
    if type(x) ~= "number" then error("kotlin.math.atan: expected number for x, got " .. type(x)) end
    return _atan2(y, x)
end

-- atan2: arc tangent of y/x using signs to determine quadrant.
function ktox_math.atan2(y, x)
    if type(y) ~= "number" then error("kotlin.math.atan2: expected number for y, got " .. type(y)) end
    if type(x) ~= "number" then error("kotlin.math.atan2: expected number for x, got " .. type(x)) end
    return _atan2(y, x)
end

-- -------------------------------------------------------------------------
-- Hyperbolic functions
-- -------------------------------------------------------------------------

function ktox_math.sinh(x)
    if type(x) ~= "number" then error("kotlin.math.sinh: expected number, got " .. type(x)) end
    return (math.exp(x) - math.exp(-x)) / 2
end

function ktox_math.cosh(x)
    if type(x) ~= "number" then error("kotlin.math.cosh: expected number, got " .. type(x)) end
    return (math.exp(x) + math.exp(-x)) / 2
end

function ktox_math.tanh(x)
    if type(x) ~= "number" then error("kotlin.math.tanh: expected number, got " .. type(x)) end
    local ep = math.exp(x)
    local em = math.exp(-x)
    return (ep - em) / (ep + em)
end

function ktox_math.asinh(x)
    if type(x) ~= "number" then error("kotlin.math.asinh: expected number, got " .. type(x)) end
    return math.log(x + math.sqrt(x * x + 1))
end

function ktox_math.acosh(x)
    if type(x) ~= "number" then error("kotlin.math.acosh: expected number, got " .. type(x)) end
    return math.log(x + math.sqrt(x * x - 1))
end

function ktox_math.atanh(x)
    if type(x) ~= "number" then error("kotlin.math.atanh: expected number, got " .. type(x)) end
    return 0.5 * math.log((1 + x) / (1 - x))
end

-- -------------------------------------------------------------------------
-- Constants
-- -------------------------------------------------------------------------

ktox_math.PI  = math.pi
ktox_math.E   = math.exp(1)
ktox_math.INF = math.huge
ktox_math.NaN = 0 / 0

-- -------------------------------------------------------------------------
-- Float / double manipulation
-- -------------------------------------------------------------------------

-- The neighbours of a double and its ulp, read from its exponent as Java's Math.nextUp, nextDown and ulp answer them:
-- x in [2^(e-1), 2^e) has neighbours 2^(e-53) apart, except that a power of two's lower neighbour is half that far,
-- and every subnormal is MIN from the next. Adding |x| * 2^-52 was right at a power of two only: 1.5 stepped over its
-- neighbour, and 1.0 stepped down a whole ulp, past 0.9999999999999999.
local KTOX_DOUBLE_MIN = 4.9406564584124654e-324
local KTOX_DOUBLE_MIN_NORMAL = 2.2250738585072014e-308

-- ulp: the distance from |x| to the next double away from zero.
function ktox_math.ulp(x)
    if type(x) ~= "number" then error("kotlin.math.ulp: expected number, got " .. type(x)) end
    if x ~= x then return x end
    x = math.abs(x)
    if x == math.huge then return math.huge end
    if x < KTOX_DOUBLE_MIN_NORMAL then return KTOX_DOUBLE_MIN end
    local _, e = math.frexp(x)
    return math.ldexp(1, e - 53)
end

-- The next double below a positive finite y.
local function ktox_next_down_positive(y)
    if y <= KTOX_DOUBLE_MIN_NORMAL then return y - KTOX_DOUBLE_MIN end
    local m, e = math.frexp(y)
    if m == 0.5 then return y - math.ldexp(1, e - 54) end
    return y - math.ldexp(1, e - 53)
end

-- nextUp: the next representable value towards +infinity.
function ktox_math.nextUp(x)
    if type(x) ~= "number" then error("kotlin.math.nextUp: expected number, got " .. type(x)) end
    if x ~= x or x == math.huge then return x end
    if x == 0 then return KTOX_DOUBLE_MIN end
    if x > 0 then return x + ktox_math.ulp(x) end
    return -ktox_next_down_positive(-x)
end

-- nextDown: the next representable value towards -infinity.
function ktox_math.nextDown(x)
    if type(x) ~= "number" then error("kotlin.math.nextDown: expected number, got " .. type(x)) end
    if x ~= x or x == -math.huge then return x end
    if x == 0 then return -KTOX_DOUBLE_MIN end
    if x > 0 then return ktox_next_down_positive(x) end
    return x - ktox_math.ulp(x)
end

-- nextTowards: the next representable value from x in the direction of y.
function ktox_math.nextTowards(x, y)
    if type(x) ~= "number" then error("kotlin.math.nextTowards: expected number for x, got " .. type(x)) end
    if type(y) ~= "number" then error("kotlin.math.nextTowards: expected number for y, got " .. type(y)) end
    if x ~= x or y ~= y then return 0 / 0 end
    if x == y then return y end
    if x < y then return ktox_math.nextUp(x) end
    return ktox_math.nextDown(x)
end

-- withSign(magnitude, sign): returns magnitude with the sign of sign.
function ktox_math.withSign(magnitude, sign)
    if type(magnitude) ~= "number" then error("kotlin.math.withSign: expected number for magnitude, got " .. type(magnitude)) end
    if type(sign) ~= "number" then error("kotlin.math.withSign: expected number for sign, got " .. type(sign)) end
    local m = math.abs(magnitude)
    -- Determine sign from the sign argument (including -0).
    if sign < 0 or (sign == 0 and (1/sign) == -math.huge) then return -m end
    return m
end

-- IEEErem: IEEE 754 remainder of x / y.
function ktox_math.IEEErem(x, y)
    if type(x) ~= "number" then error("kotlin.math.IEEErem: expected number for x, got " .. type(x)) end
    if type(y) ~= "number" then error("kotlin.math.IEEErem: expected number for y, got " .. type(y)) end
    -- IEEE remainder: x - y * round(x/y) with round-half-to-even.
    local n = x / y
    local rounded = math.floor(n + 0.5)
    -- Tie-breaking: round to even.
    if n - math.floor(n) == 0.5 and math.floor(n) % 2 == 0 then
        rounded = math.floor(n)
    end
    return x - y * rounded
end

-- roundToLong is defined next to `round`/`roundToInt`, where the three contracts can be read
-- against each other. It used to be redefined HERE, silently overriding the earlier body.

-- -------------------------------------------------------------------------
-- Integer bit operations (exposed on ktox_math for kotlin.math extension access)
-- In Kotlin these are extension functions on Int/Long: n.countOneBits() etc.
-- In Lua they are called as ktox_math.countOneBits(n) via receiver dispatch.
-- Requires Lua 5.3+ bitwise operators. Falls back gracefully on older Lua.
-- -------------------------------------------------------------------------

-- These 32-bit Int bit-ops are implemented with ARITHMETIC (mod / floor-div / mul by powers of two),
-- NOT Lua 5.3 bitwise operators (`&`, `>>`, `<<`, `|`). The operators are a *parse* error under Lua
-- 5.1 / LuaJIT (common embedded runtimes), which would break loading this whole module. Arithmetic parses on
-- every Lua version and is exact for 32-bit values (every power of two up to 2^32 is exact in a
-- double). `n % 0x100000000` reduces to the unsigned 32-bit range (Lua's floored `%` maps negatives
-- to their unsigned representation).

-- countOneBits: number of set bits in the 32-bit representation of n.
function ktox_math.countOneBits(n)
    if type(n) ~= "number" then error("Int.countOneBits: expected number, got " .. type(n)) end
    n = n % 0x100000000 -- treat as 32-bit unsigned
    local count = 0
    while n > 0 do
        count = count + (n % 2)
        n = math.floor(n / 2)
    end
    return count
end

-- countLeadingZeroBits: number of leading zero bits in 32-bit representation.
function ktox_math.countLeadingZeroBits(n)
    if type(n) ~= "number" then error("Int.countLeadingZeroBits: expected number, got " .. type(n)) end
    n = n % 0x100000000
    if n == 0 then return 32 end
    local count = 0
    local mask = 0x80000000
    while math.floor(n / mask) % 2 == 0 do
        count = count + 1
        mask = math.floor(mask / 2)
    end
    return count
end

-- countTrailingZeroBits: number of trailing zero bits in 32-bit representation.
function ktox_math.countTrailingZeroBits(n)
    if type(n) ~= "number" then error("Int.countTrailingZeroBits: expected number, got " .. type(n)) end
    n = n % 0x100000000
    if n == 0 then return 32 end
    local count = 0
    while n % 2 == 0 do
        count = count + 1
        n = math.floor(n / 2)
    end
    return count
end

-- takeHighestOneBit: value with only the highest set bit of n.
function ktox_math.takeHighestOneBit(n)
    if type(n) ~= "number" then error("Int.takeHighestOneBit: expected number, got " .. type(n)) end
    n = n % 0x100000000
    if n == 0 then return 0 end
    local bit = 1
    while bit * 2 <= n do bit = bit * 2 end
    return _signed32(bit)
end

-- takeLowestOneBit: value with only the lowest set bit of n.
function ktox_math.takeLowestOneBit(n)
    if type(n) ~= "number" then error("Int.takeLowestOneBit: expected number, got " .. type(n)) end
    n = n % 0x100000000
    if n == 0 then return 0 end
    local bit = 1
    while n % 2 == 0 do
        n = math.floor(n / 2)
        bit = bit * 2
    end
    return _signed32(bit)
end

-- rotateLeft: rotate n left by bitCount positions in 32-bit space.
function ktox_math.rotateLeft(n, bitCount)
    if type(n) ~= "number" then error("Int.rotateLeft: expected number for n, got " .. type(n)) end
    if type(bitCount) ~= "number" then error("Int.rotateLeft: expected number for bitCount, got " .. type(bitCount)) end
    n = n % 0x100000000
    bitCount = bitCount % 32
    if bitCount == 0 then return _signed32(n) end
    -- Keep the low (32 - bitCount) bits and shift them up; the top bitCount bits wrap to the bottom.
    -- Both parts are < 2^32 and non-overlapping, so `+` is the bitwise OR.
    local high = (n % (2 ^ (32 - bitCount))) * (2 ^ bitCount)
    local low = math.floor(n / (2 ^ (32 - bitCount)))
    return _signed32(high + low)
end

-- rotateRight: rotate n right by bitCount positions in 32-bit space.
function ktox_math.rotateRight(n, bitCount)
    if type(n) ~= "number" then error("Int.rotateRight: expected number for n, got " .. type(n)) end
    if type(bitCount) ~= "number" then error("Int.rotateRight: expected number for bitCount, got " .. type(bitCount)) end
    n = n % 0x100000000
    bitCount = bitCount % 32
    if bitCount == 0 then return _signed32(n) end
    -- The low bitCount bits wrap to the top; the rest shift down. Non-overlapping, so `+` is OR.
    local high = (n % (2 ^ bitCount)) * (2 ^ (32 - bitCount))
    local low = math.floor(n / (2 ^ bitCount))
    return _signed32(high + low)
end
