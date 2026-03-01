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

function ktox_math.max(a, b)
    if type(a) ~= "number" then error("kotlin.math.max: expected number for a, got " .. type(a)) end
    if type(b) ~= "number" then error("kotlin.math.max: expected number for b, got " .. type(b)) end
    return math.max(a, b)
end

function ktox_math.min(a, b)
    if type(a) ~= "number" then error("kotlin.math.min: expected number for a, got " .. type(a)) end
    if type(b) ~= "number" then error("kotlin.math.min: expected number for b, got " .. type(b)) end
    return math.min(a, b)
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

ktox_math.PI = math.pi
ktox_math.E  = math.exp(1)
