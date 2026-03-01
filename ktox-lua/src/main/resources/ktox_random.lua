-- ktox_random.lua
-- Lua runtime support for kotlin.random transpilation.
-- Uses Lua's math.random / math.randomseed as the underlying source of randomness.
--
-- All functions are exposed as fields of the ktox_random table so that
-- transpiled calls like `ktox_random.nextInt(n)` work correctly.

if _G.ktox_random_loaded then return end
_G.ktox_random_loaded = true

ktox_random = {}

-- -------------------------------------------------------------------------
-- nextInt
-- -------------------------------------------------------------------------

-- nextInt(): returns a random Int in [Int.MIN_VALUE, Int.MAX_VALUE].
-- nextInt(until): returns a random Int in [0, until).
-- nextInt(from, until): returns a random Int in [from, until).
function ktox_random.nextInt(from, until_val)
    if from == nil then
        -- No arguments: full integer range (using 32-bit signed range for compatibility).
        return math.random(-2147483648, 2147483647)
    elseif until_val == nil then
        -- Single argument: until (exclusive). Range is [0, from).
        if type(from) ~= "number" then
            error("Random.nextInt: expected number, got " .. type(from))
        end
        if from <= 0 then error("Random.nextInt: until must be positive, got " .. tostring(from)) end
        return math.random(0, from - 1)
    else
        -- Two arguments: from (inclusive), until (exclusive).
        if type(from) ~= "number" then
            error("Random.nextInt: expected number for from, got " .. type(from))
        end
        if type(until_val) ~= "number" then
            error("Random.nextInt: expected number for until, got " .. type(until_val))
        end
        if from >= until_val then
            error("Random.nextInt: from (" .. tostring(from) .. ") must be < until (" .. tostring(until_val) .. ")")
        end
        return math.random(from, until_val - 1)
    end
end

-- -------------------------------------------------------------------------
-- nextLong
-- -------------------------------------------------------------------------

-- nextLong(): returns a random Long (full 64-bit range; uses Lua number precision).
-- nextLong(until): returns a random Long in [0, until).
-- nextLong(from, until): returns a random Long in [from, until).
function ktox_random.nextLong(from, until_val)
    -- Delegate to nextInt (Lua numbers are doubles; full 64-bit integers are not natively supported).
    return ktox_random.nextInt(from, until_val)
end

-- -------------------------------------------------------------------------
-- nextFloat / nextDouble
-- -------------------------------------------------------------------------

-- nextFloat(): returns a random Float in [0.0, 1.0).
function ktox_random.nextFloat()
    return math.random()
end

-- nextDouble(): returns a random Double in [0.0, 1.0).
-- nextDouble(until): returns a random Double in [0.0, until).
-- nextDouble(from, until): returns a random Double in [from, until).
function ktox_random.nextDouble(from, until_val)
    if from == nil then
        return math.random()
    elseif until_val == nil then
        if type(from) ~= "number" then
            error("Random.nextDouble: expected number, got " .. type(from))
        end
        if from <= 0 then error("Random.nextDouble: until must be positive") end
        return math.random() * from
    else
        if type(from) ~= "number" then
            error("Random.nextDouble: expected number for from, got " .. type(from))
        end
        if type(until_val) ~= "number" then
            error("Random.nextDouble: expected number for until, got " .. type(until_val))
        end
        if from >= until_val then
            error("Random.nextDouble: from must be < until")
        end
        return from + math.random() * (until_val - from)
    end
end

-- -------------------------------------------------------------------------
-- nextBoolean
-- -------------------------------------------------------------------------

function ktox_random.nextBoolean()
    return math.random(0, 1) == 1
end

-- -------------------------------------------------------------------------
-- nextBits
-- -------------------------------------------------------------------------

-- nextBits(bitCount): returns a non-negative Int with the given number of random bits.
function ktox_random.nextBits(bitCount)
    if type(bitCount) ~= "number" then
        error("Random.nextBits: expected number, got " .. type(bitCount))
    end
    if bitCount < 0 or bitCount > 32 then
        error("Random.nextBits: bitCount must be in 0..32, got " .. tostring(bitCount))
    end
    if bitCount == 0 then return 0 end
    return math.random(0, (2 ^ bitCount) - 1)
end
