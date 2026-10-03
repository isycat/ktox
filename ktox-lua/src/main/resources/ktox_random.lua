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
-- Seeded instance: kotlin.random's XorWowRandom, bit for bit
-- =========================================================================
-- Random(seed) is XorWowRandom(seed.toInt(), (seed shr 32).toInt()) - an Int seed's sign in the second word - and
-- each member below is kotlin.random.Random's own algorithm over it, so a seeded program answers the sequence the JVM
-- answers for that seed. A Long past 2^53 is no lua number (documented): nextLong() is exact while it fits, and
-- nextLong(bound) reads the 64 bits it draws in halves, exact for a bound below 2^37.
local _band, _bor, _bxor, _bnot = bit.band, bit.bor, bit.bxor, bit.bnot
local _lshift, _rshift, _tobit = bit.lshift, bit.rshift, bit.tobit
local _TWO32 = 4294967296

local function _u32(v) return v % _TWO32 end

-- An Int's low byte as the Byte Kotlin's toByte() answers.
local function _toByte(v)
    local b = _band(v, 255)
    if b >= 128 then return b - 256 end
    return b
end

-- 31 - countLeadingZeroBits: the index of the highest set bit (31 for a negative Int).
local function _fastLog2(value)
    if value < 0 then return 31 end
    local r = -1
    while value > 0 do
        value = _rshift(value, 1)
        r = r + 1
    end
    return r
end

local function _rangeError(from, until_val)
    ktox_throw("IllegalArgumentException", "Random range is empty: [" .. ktox_tostring(from) .. ", " .. ktox_tostring(until_val) .. ").")
end

-- The double below a finite x, as Math.nextDown answers it (nextDouble's upper clamp).
local function _nextDown(x)
    if x == 0 then return -4.9406564584124654e-324 end
    local m, e = math.frexp(math.abs(x))
    local step = math.ldexp(1, e - 53)
    if math.abs(x) < 2.2250738585072014e-308 then step = 4.9406564584124654e-324 end
    if x > 0 and m == 0.5 and x >= 2.2250738585072014e-308 then step = step / 2 end
    return x - step
end

local function _new_random(seed)
    local seed1 = _tobit(seed % _TWO32)
    local seed2 = _tobit(math.floor(seed / _TWO32) % _TWO32)
    local x, y, z, w = seed1, seed2, 0, 0
    local v = _bnot(seed1)
    local addend = _bxor(_lshift(seed1, 10), _rshift(seed2, 4))
    if _bor(x, y, z, w, v) == 0 then
        ktox_throw("IllegalArgumentException", "Initial state must have at least one non-zero element.")
    end
    local rng = {}

    local function nextInt32()
        local t = x
        t = _bxor(t, _rshift(t, 2))
        x = y
        y = z
        z = w
        local v0 = v
        w = v0
        t = _bxor(_bxor(t, _lshift(t, 1)), _bxor(v0, _lshift(v0, 4)))
        v = t
        addend = _tobit(addend + 362437)
        return _tobit(t + addend)
    end
    -- Some trivial seeds draw zeroes in their upper bits for a while, so Kotlin discards the first 64.
    for _ = 1, 64 do nextInt32() end

    local function nextBits(bitCount)
        local r = nextInt32()
        if bitCount == 0 then return 0 end
        if bitCount >= 32 then return r end
        return _rshift(r, 32 - bitCount)
    end

    local function nextIntRange(from, until_val)
        if not (until_val > from) then _rangeError(from, until_val) end
        local n = _tobit(until_val - from)
        if n > 0 or n == -2147483648 then
            local rnd
            if _band(n, -n) == n then
                rnd = nextBits(_fastLog2(n))
            else
                local vv
                repeat
                    local bits = _rshift(nextInt32(), 1)
                    vv = bits % n
                until _tobit(bits - vv + (n - 1)) >= 0
                rnd = vv
            end
            return _tobit(from + rnd)
        end
        while true do
            local rnd = nextInt32()
            if rnd >= from and rnd < until_val then return rnd end
        end
    end

    local function nextLong64()
        local hi = nextInt32()
        local lo = nextInt32()
        return hi * _TWO32 + lo
    end

    -- (bitsHi * 2^32 + bitsLo) % n, in halves.
    local function mod64(bitsHi, bitsLo, n)
        local r = bitsHi % n
        r = (r * 65536 + math.floor(bitsLo / 65536)) % n
        return (r * 65536 + bitsLo % 65536) % n
    end

    local function nextLongRange(from, until_val)
        if not (until_val > from) then _rangeError(from, until_val) end
        local n = until_val - from
        if n > 0 then
            local rnd
            local nLow = n % _TWO32
            local nHigh = math.floor(n / _TWO32)
            local powerOfTwo
            if nLow == 0 then
                powerOfTwo = nHigh > 0 and _band(nHigh, nHigh - 1) == 0
            else
                powerOfTwo = nHigh == 0 and _band(_tobit(nLow), _tobit(nLow - 1)) == 0
            end
            if powerOfTwo then
                if nLow ~= 0 then
                    rnd = _u32(nextBits(_fastLog2(_tobit(nLow))))
                elseif nHigh == 1 then
                    rnd = _u32(nextInt32())
                else
                    rnd = nextBits(_fastLog2(nHigh)) * _TWO32 + _u32(nextInt32())
                end
            else
                local vv
                while true do
                    local hi = nextInt32()
                    local lo = nextInt32()
                    -- (hi:lo) ushr 1, as two unsigned words.
                    local bitsHi = _rshift(hi, 1)
                    local bitsLo = _band(hi, 1) * 2147483648 + _rshift(lo, 1)
                    vv = mod64(bitsHi, bitsLo, n)
                    -- Kotlin draws again while bits - v + (n - 1) overflows a Long: bits at or past 2^63 - (n - 1 - v).
                    local d = n - 1 - vv
                    local overflow = false
                    if d >= 1 then
                        local high = 2147483647 - math.floor((d - 1) / _TWO32)
                        local low = _TWO32 - 1 - (d - 1) % _TWO32
                        overflow = bitsHi > high or (bitsHi == high and bitsLo >= low)
                    end
                    if not overflow then break end
                end
                rnd = vv
            end
            return from + rnd
        end
        while true do
            local rnd = nextLong64()
            if rnd >= from and rnd < until_val then return rnd end
        end
    end

    local function nextDouble01()
        local high = nextBits(26)
        return (high * 134217728 + nextBits(27)) / 9007199254740992
    end

    function rng:nextInt(from, until_val)
        if from == nil then return nextInt32() end
        if until_val == nil then return nextIntRange(0, from) end
        return nextIntRange(from, until_val)
    end

    function rng:nextLong(from, until_val)
        if from == nil then return nextLong64() end
        if until_val == nil then return nextLongRange(0, from) end
        return nextLongRange(from, until_val)
    end

    function rng:nextBits(bitCount)
        return nextBits(bitCount)
    end

    function rng:nextBoolean()
        return nextBits(1) ~= 0
    end

    function rng:nextFloat()
        return nextBits(24) / 16777216
    end

    function rng:nextDouble(from, until_val)
        if from == nil then return nextDouble01() end
        if until_val == nil then from, until_val = 0, from end
        if not (until_val > from) then _rangeError(from, until_val) end
        local size = until_val - from
        local r
        if size == math.huge and from > -math.huge and until_val < math.huge then
            local r1 = nextDouble01() * (until_val / 2 - from / 2)
            r = from + r1 + r1
        else
            r = from + nextDouble01() * size
        end
        if r >= until_val then return _nextDown(until_val) end
        return r
    end

    function rng:nextBytes(size)
        local bytes = {}
        local position = 0
        for _ = 1, math.floor(size / 4) do
            local value = nextInt32()
            for k = 0, 3 do bytes[position + k + 1] = _toByte(_rshift(value, 8 * k)) end
            position = position + 4
        end
        local remainder = size - position
        local last = nextBits(remainder * 8)
        for i = 0, remainder - 1 do bytes[position + i + 1] = _toByte(_rshift(last, i * 8)) end
        return bytes
    end

    -- MutableList.shuffle(random): from the last index down, each element swapped with one drawn below it.
    function rng:shuffle(list)
        for i = #list - 1, 1, -1 do
            local j = nextIntRange(0, i + 1)
            list[i + 1], list[j + 1] = list[j + 1], list[i + 1]
        end
        return list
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

-- nextBytes(size): a table of `size` random Bytes, -128..127 as Kotlin's (0..255 printed a Byte no Kotlin has).
function ktox_random.nextBytes(size)
    if type(size) ~= "number" then error("Random.nextBytes: expected number, got " .. type(size)) end
    local bytes = {}
    for i = 1, size do
        bytes[i] = math.random(0, 255) - 128
    end
    return bytes
end

-- =========================================================================
-- Random.Default: alias for the global ktox_random.
-- =========================================================================
ktox_random.Default = ktox_random

-- The default Random held as a value (`val r: Random = Random`, a Random parameter handed the default) is called as an
-- instance: `r:nextInt(n)` hands the module itself in first, which each member takes off.
for _, name in ipairs({ "nextInt", "nextLong", "nextFloat", "nextDouble", "nextBoolean", "nextBits", "nextBytes", "shuffle" }) do
    local member = ktox_random[name]
    ktox_random[name] = function(first, ...)
        if first == ktox_random then return member(...) end
        return member(first, ...)
    end
end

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

