-- ktox_time.lua
-- Lua runtime support for kotlin.time transpilation.
-- Implements Duration and a basic TimeSource using os.clock / os.time.
--
-- Durations are represented as plain numbers (nanoseconds) internally.
-- All Duration factory functions and properties are in the ktox_time table.

if _G.ktox_time_loaded then return end
_G.ktox_time_loaded = true

ktox_time = {}

-- -------------------------------------------------------------------------
-- Internal constants
-- -------------------------------------------------------------------------

local NS_PER_US   = 1000
local NS_PER_MS   = 1000000
local NS_PER_SEC  = 1000000000
local NS_PER_MIN  = 60000000000
local NS_PER_HOUR = 3600000000000
local NS_PER_DAY  = 86400000000000

-- -------------------------------------------------------------------------
-- Duration: a value type represented as nanoseconds (a Lua number).
-- -------------------------------------------------------------------------
-- Kotlin API: Duration.seconds(n), Duration.milliseconds(n), etc.
-- All Duration constructors return the value in nanoseconds.
--
-- Companion-style factory functions (transpiled as Duration.seconds(n)):
ktox_time.Duration = {}

-- ZERO and INFINITE constants.
ktox_time.Duration.ZERO     = 0
ktox_time.Duration.INFINITE = math.huge

-- Factory functions.
function ktox_time.Duration.nanoseconds(n)
    if type(n) ~= "number" then error("Duration.nanoseconds: expected number, got " .. type(n)) end
    return n
end

function ktox_time.Duration.microseconds(n)
    if type(n) ~= "number" then error("Duration.microseconds: expected number, got " .. type(n)) end
    return n * NS_PER_US
end

function ktox_time.Duration.milliseconds(n)
    if type(n) ~= "number" then error("Duration.milliseconds: expected number, got " .. type(n)) end
    return n * NS_PER_MS
end

function ktox_time.Duration.seconds(n)
    if type(n) ~= "number" then error("Duration.seconds: expected number, got " .. type(n)) end
    return n * NS_PER_SEC
end

function ktox_time.Duration.minutes(n)
    if type(n) ~= "number" then error("Duration.minutes: expected number, got " .. type(n)) end
    return n * NS_PER_MIN
end

function ktox_time.Duration.hours(n)
    if type(n) ~= "number" then error("Duration.hours: expected number, got " .. type(n)) end
    return n * NS_PER_HOUR
end

function ktox_time.Duration.days(n)
    if type(n) ~= "number" then error("Duration.days: expected number, got " .. type(n)) end
    return n * NS_PER_DAY
end

-- -------------------------------------------------------------------------
-- Duration properties (transpiled as duration.inWholeSeconds, etc.)
-- Implemented as functions that take the duration value as the first argument.
-- -------------------------------------------------------------------------

function ktox_time.Duration.inWholeNanoseconds(d)
    if type(d) ~= "number" then error("Duration.inWholeNanoseconds: expected number (duration), got " .. type(d)) end
    return math.floor(d)
end

function ktox_time.Duration.inWholeMicroseconds(d)
    if type(d) ~= "number" then error("Duration.inWholeMicroseconds: expected number (duration), got " .. type(d)) end
    return math.floor(d / NS_PER_US)
end

function ktox_time.Duration.inWholeMilliseconds(d)
    if type(d) ~= "number" then error("Duration.inWholeMilliseconds: expected number (duration), got " .. type(d)) end
    return math.floor(d / NS_PER_MS)
end

function ktox_time.Duration.inWholeSeconds(d)
    if type(d) ~= "number" then error("Duration.inWholeSeconds: expected number (duration), got " .. type(d)) end
    return math.floor(d / NS_PER_SEC)
end

function ktox_time.Duration.inWholeMinutes(d)
    if type(d) ~= "number" then error("Duration.inWholeMinutes: expected number (duration), got " .. type(d)) end
    return math.floor(d / NS_PER_MIN)
end

function ktox_time.Duration.inWholeHours(d)
    if type(d) ~= "number" then error("Duration.inWholeHours: expected number (duration), got " .. type(d)) end
    return math.floor(d / NS_PER_HOUR)
end

function ktox_time.Duration.inWholeDays(d)
    if type(d) ~= "number" then error("Duration.inWholeDays: expected number (duration), got " .. type(d)) end
    return math.floor(d / NS_PER_DAY)
end

-- inSeconds: the duration as a Double in fractional seconds.
function ktox_time.Duration.inSeconds(d)
    if type(d) ~= "number" then error("Duration.inSeconds: expected number (duration), got " .. type(d)) end
    return d / NS_PER_SEC
end

-- -------------------------------------------------------------------------
-- Duration arithmetic helpers (plus/minus/times).
-- Durations are numbers, so Lua +/-/* operators work directly; these
-- helpers exist for explicit dispatch where needed.
-- -------------------------------------------------------------------------

function ktox_time.Duration.plus(a, b)
    if type(a) ~= "number" then error("Duration.plus: expected number for a, got " .. type(a)) end
    if type(b) ~= "number" then error("Duration.plus: expected number for b, got " .. type(b)) end
    return a + b
end

function ktox_time.Duration.minus(a, b)
    if type(a) ~= "number" then error("Duration.minus: expected number for a, got " .. type(a)) end
    if type(b) ~= "number" then error("Duration.minus: expected number for b, got " .. type(b)) end
    return a - b
end

function ktox_time.Duration.times(d, factor)
    if type(d) ~= "number" then error("Duration.times: expected number for duration, got " .. type(d)) end
    if type(factor) ~= "number" then error("Duration.times: expected number for factor, got " .. type(factor)) end
    return d * factor
end

-- -------------------------------------------------------------------------
-- TimeSource.Monotonic: a basic monotonic clock using os.clock().
-- -------------------------------------------------------------------------

ktox_time.TimeSource = {}
ktox_time.TimeSource.Monotonic = {}

-- markNow(): returns a TimeMark (a table holding the os.clock() value at capture).
function ktox_time.TimeSource.Monotonic.markNow()
    return { _t = os.clock() }
end

-- -------------------------------------------------------------------------
-- TimeMark: duration since the mark was taken.
-- -------------------------------------------------------------------------

-- elapsedNow(): returns a Duration (nanoseconds) since the mark was taken.
-- Note: os.clock() precision is platform-dependent (typically microseconds).
function ktox_time.timeMark_elapsedNow(mark)
    if type(mark) ~= "table" or type(mark._t) ~= "number" then
        error("TimeMark.elapsedNow: expected a TimeMark table, got " .. type(mark))
    end
    return (os.clock() - mark._t) * NS_PER_SEC
end

-- hasPassedMs(mark, ms): returns true when ms milliseconds have elapsed since mark.
function ktox_time.timeMark_hasPassedMs(mark, ms)
    return ktox_time.timeMark_elapsedNow(mark) >= ms * NS_PER_MS
end
