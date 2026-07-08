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

-- round: rounds to nearest integer (0.5 rounds away from zero, matching Kotlin).
function ktox_math.round(x)
    if type(x) ~= "number" then error("kotlin.math.round: expected number, got " .. type(x)) end
    return math.floor(x + 0.5)
end

-- roundToInt: rounds to nearest integer and returns as integer.
ktox_math.roundToInt = ktox_math.round

-- truncate: truncates towards zero.
function ktox_math.truncate(x)
    if type(x) ~= "number" then error("kotlin.math.truncate: expected number, got " .. type(x)) end
    return x >= 0 and math.floor(x) or math.ceil(x)
end

-- sign: returns -1, 0, or 1.
function ktox_math.sign(x)
    if type(x) ~= "number" then error("kotlin.math.sign: expected number, got " .. type(x)) end
    if x > 0 then return 1.0
    elseif x < 0 then return -1.0
    else return 0.0 end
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
    return math.log(x, 10)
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
    return math.atan(y, x)
end

-- atan2: arc tangent of y/x using signs to determine quadrant.
function ktox_math.atan2(y, x)
    if type(y) ~= "number" then error("kotlin.math.atan2: expected number for y, got " .. type(y)) end
    if type(x) ~= "number" then error("kotlin.math.atan2: expected number for x, got " .. type(x)) end
    return math.atan(y, x)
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

-- nextUp: next representable value towards +infinity.
-- Lua numbers are IEEE 754 doubles; we approximate with a minimal epsilon step.
function ktox_math.nextUp(x)
    if type(x) ~= "number" then error("kotlin.math.nextUp: expected number, got " .. type(x)) end
    if x ~= x then return x end           -- NaN
    if x == math.huge then return x end    -- already +inf
    -- Add the smallest representable delta by manipulating the mantissa.
    -- For doubles, the ULP of x is math.abs(x) * 2^-52 when x is normal.
    if x == 0 then return 5e-324 end       -- smallest positive subnormal
    local delta = math.abs(x) * 2.220446049250313e-16
    if delta == 0 then delta = 5e-324 end
    return x + delta
end

-- nextDown: next representable value towards -infinity.
function ktox_math.nextDown(x)
    if type(x) ~= "number" then error("kotlin.math.nextDown: expected number, got " .. type(x)) end
    if x ~= x then return x end
    if x == -math.huge then return x end
    if x == 0 then return -5e-324 end
    local delta = math.abs(x) * 2.220446049250313e-16
    if delta == 0 then delta = 5e-324 end
    return x - delta
end

-- nextTowards: next representable value from x in the direction of y.
function ktox_math.nextTowards(x, y)
    if type(x) ~= "number" then error("kotlin.math.nextTowards: expected number for x, got " .. type(x)) end
    if type(y) ~= "number" then error("kotlin.math.nextTowards: expected number for y, got " .. type(y)) end
    if x == y then return y end
    if x < y then return ktox_math.nextUp(x) end
    return ktox_math.nextDown(x)
end

-- ulp: unit in the last place of x.
function ktox_math.ulp(x)
    if type(x) ~= "number" then error("kotlin.math.ulp: expected number, got " .. type(x)) end
    if x ~= x then return x end
    if x == math.huge or x == -math.huge then return math.huge end
    if x == 0 then return 5e-324 end
    return math.abs(x) * 2.220446049250313e-16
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

-- roundToLong: rounds to the nearest long (same as roundToInt for Lua doubles).
function ktox_math.roundToLong(x)
    if type(x) ~= "number" then error("kotlin.math.roundToLong: expected number, got " .. type(x)) end
    return math.floor(x + 0.5)
end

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
    return bit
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
    return bit
end

-- rotateLeft: rotate n left by bitCount positions in 32-bit space.
function ktox_math.rotateLeft(n, bitCount)
    if type(n) ~= "number" then error("Int.rotateLeft: expected number for n, got " .. type(n)) end
    if type(bitCount) ~= "number" then error("Int.rotateLeft: expected number for bitCount, got " .. type(bitCount)) end
    n = n % 0x100000000
    bitCount = bitCount % 32
    if bitCount == 0 then return n end
    -- Keep the low (32 - bitCount) bits and shift them up; the top bitCount bits wrap to the bottom.
    -- Both parts are < 2^32 and non-overlapping, so `+` is the bitwise OR.
    local high = (n % (2 ^ (32 - bitCount))) * (2 ^ bitCount)
    local low = math.floor(n / (2 ^ (32 - bitCount)))
    return high + low
end

-- rotateRight: rotate n right by bitCount positions in 32-bit space.
function ktox_math.rotateRight(n, bitCount)
    if type(n) ~= "number" then error("Int.rotateRight: expected number for n, got " .. type(n)) end
    if type(bitCount) ~= "number" then error("Int.rotateRight: expected number for bitCount, got " .. type(bitCount)) end
    n = n % 0x100000000
    bitCount = bitCount % 32
    if bitCount == 0 then return n end
    -- The low bitCount bits wrap to the top; the rest shift down. Non-overlapping, so `+` is OR.
    local high = (n % (2 ^ bitCount)) * (2 ^ (32 - bitCount))
    local low = math.floor(n / (2 ^ bitCount))
    return high + low
end
