-- ktox_random.lua
-- Lua runtime support for kotlin.random transpilation.
-- Uses Lua's math.random / math.randomseed as the underlying source of randomness
-- for the global ktox_random (= kotlin.random.Random / Random.Default).
--
-- Seeded instances (Random(seed)) are implemented with a simple 64-bit LCG so
-- they are independent of Lua's global RNG state.
--
-- All functions are exposed as fields of the ktox_random table so that
-- transpiled calls like `ktox_random.nextInt(n)` work correctly.

if _G.ktox_random_loaded then return end
_G.ktox_random_loaded = true

require("ktox-lib")

-- `list.random()` is ktox-lib's `ktox_random(t)`, which shares this module's name: the module answers that call too.
local _random_element = rawget(_G, "ktox_random")
ktox_random = setmetatable({}, {__call = function(_, t) return _random_element(t) end})

-- =========================================================================
-- Seeded instance (LCG-based, compatible with Lua 5.1+)
-- =========================================================================
-- Returns a new independent Random object seeded with `seed`.
-- Implements the same nextInt / nextDouble / nextBoolean / nextBits API.

local function _lcg_next(state)
    -- 64-bit LCG constants from Knuth (MMIX): a=6364136223846793005, c=1442695040888963407
    -- We approximate using Lua doubles (53-bit mantissa) with a simpler 32-bit variant.
    local a = 1664525
    local c = 1013904223
    local m = 2 ^ 32
    state[1] = (a * state[1] + c) % m
    return state[1]
end

local function _new_random(seed)
    local state = { seed % (2 ^ 32) }
    local rng = {}

    function rng:nextInt(from, until_val)
        local r = _lcg_next(state)
        if from == nil then
            return math.floor(r) - 2147483648
        elseif until_val == nil then
            if type(from) ~= "number" then error("Random.nextInt: expected number, got " .. type(from)) end
            if from <= 0 then error("Random.nextInt: until must be positive, got " .. tostring(from)) end
            return math.floor(r % from)
        else
            if type(from) ~= "number" then error("Random.nextInt: expected number for from, got " .. type(from)) end
            if type(until_val) ~= "number" then error("Random.nextInt: expected number for until, got " .. type(until_val)) end
            if from >= until_val then error("Random.nextInt: from must be < until") end
            return from + math.floor(r % (until_val - from))
        end
    end

    function rng:nextLong(from, until_val)
        return self:nextInt(from, until_val)
    end

    function rng:nextFloat()
        return _lcg_next(state) / (2 ^ 32)
    end

    function rng:nextDouble(from, until_val)
        local r = _lcg_next(state) / (2 ^ 32)
        if from == nil then return r end
        if until_val == nil then
            if type(from) ~= "number" then error("Random.nextDouble: expected number, got " .. type(from)) end
            if from <= 0 then error("Random.nextDouble: until must be positive") end
            return r * from
        end
        if type(from) ~= "number" then error("Random.nextDouble: expected number for from, got " .. type(from)) end
        if type(until_val) ~= "number" then error("Random.nextDouble: expected number for until, got " .. type(until_val)) end
        if from >= until_val then error("Random.nextDouble: from must be < until") end
        return from + r * (until_val - from)
    end

    function rng:nextBoolean()
        return _lcg_next(state) % 2 == 1
    end

    function rng:nextBits(bitCount)
        if type(bitCount) ~= "number" then error("Random.nextBits: expected number, got " .. type(bitCount)) end
        if bitCount < 0 or bitCount > 32 then error("Random.nextBits: bitCount must be in 0..32, got " .. tostring(bitCount)) end
        if bitCount == 0 then return 0 end
        return _lcg_next(state) % (2 ^ bitCount)
    end

    function rng:shuffle(list)
        if type(list) ~= "table" then error("Random.shuffle: expected table, got " .. type(list)) end
        local n = #list
        for i = n, 2, -1 do
            local j = self:nextInt(0, i) + 1
            list[i], list[j] = list[j], list[i]
        end
        return list
    end

    function rng:nextBytes(size)
        if type(size) ~= "number" then error("Random.nextBytes: expected number, got " .. type(size)) end
        local bytes = {}
        for i = 1, size do
            bytes[i] = _lcg_next(state) % 256
        end
        return bytes
    end

    return rng
end

-- =========================================================================
-- Global / Default random (delegates to Lua's built-in math.random)
-- =========================================================================

-- Kotlin's Random.Default is entropy-seeded; bare Lua 5.1's math.random is NOT — a fresh VM
-- (every Dota match) replays the identical sequence, so the first shop roll of every game was
-- the same. Seed once at load from whatever entropy the host offers: the clock when os is
-- exposed, and a heap address (per-boot ASLR) when it is not. The first draws of a freshly
-- seeded 5.1 LCG correlate with the seed, so a few are discarded.
do
    local seed = 0
    if os ~= nil and os.time ~= nil then seed = os.time() end
    if os ~= nil and os.clock ~= nil then seed = seed + os.clock() * 1000000 end
    local address = tostring({}):match("0[xX](%x+)")
    if address ~= nil then
        seed = seed + (tonumber(address:sub(-8), 16) or 0)
    end
    math.randomseed(seed % 2147483647)
    math.random()
    math.random()
    math.random()
end

-- nextInt(): returns a random Int in [Int.MIN_VALUE, Int.MAX_VALUE].
-- nextInt(until): returns a random Int in [0, until).
-- nextInt(from, until): returns a random Int in [from, until).
function ktox_random.nextInt(from, until_val)
    if from == nil then
        return math.random(-2147483648, 2147483647)
    elseif until_val == nil then
        if type(from) ~= "number" then
            error("Random.nextInt: expected number, got " .. type(from))
        end
        if from <= 0 then error("Random.nextInt: until must be positive, got " .. tostring(from)) end
        return math.random(0, from - 1)
    else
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

-- nextLong: delegates to nextInt.
function ktox_random.nextLong(from, until_val)
    return ktox_random.nextInt(from, until_val)
end

-- nextFloat: returns a random Float in [0.0, 1.0).
function ktox_random.nextFloat()
    return math.random()
end

-- nextDouble: returns a random Double in [0.0, 1.0) or [from, until).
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

-- nextBoolean: returns a random Boolean.
function ktox_random.nextBoolean()
    return math.random(0, 1) == 1
end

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

-- shuffle(list): shuffles a table in-place and returns it.
function ktox_random.shuffle(list)
    if type(list) ~= "table" then error("Random.shuffle: expected table, got " .. type(list)) end
    local n = #list
    for i = n, 2, -1 do
        local j = math.random(1, i)
        list[i], list[j] = list[j], list[i]
    end
    return list
end

-- nextBytes(size): returns a table of `size` random byte values (0-255).
function ktox_random.nextBytes(size)
    if type(size) ~= "number" then error("Random.nextBytes: expected number, got " .. type(size)) end
    local bytes = {}
    for i = 1, size do
        bytes[i] = math.random(0, 255)
    end
    return bytes
end

-- =========================================================================
-- Random.Default: alias for the global ktox_random.
-- =========================================================================
ktox_random.Default = ktox_random

-- =========================================================================
-- Random(seed) constructor: returns a new seeded Random instance.
-- Transpiler routes `Random(seed)` constructor calls to ktox_random_new(seed).
-- =========================================================================
function ktox_random_new(seed)
    if seed == nil then
        -- Unseeded: return the global instance.
        return ktox_random
    end
    if type(seed) ~= "number" then
        error("Random(seed): expected number, got " .. type(seed))
    end
    return _new_random(math.floor(seed))
end

