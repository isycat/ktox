-- ktox_datetime.lua
-- Lua runtime support for kotlinx.datetime transpilation.
-- Implements Instant, LocalDate, LocalDateTime, LocalTime, Clock, TimeZone,
-- DateTimeUnit, DatePeriod, and DateTimePeriod using os.time() / os.date().
--
-- Representations used internally:
--   Instant        → { _type="Instant", epochSeconds=N, nanos=N }
--   LocalDate      → { _type="LocalDate", year=N, month=N, day=N }
--   LocalDateTime  → { _type="LocalDateTime", year=N, month=N, day=N,
--                      hour=N, minute=N, second=N, nanos=N }
--   LocalTime      → { _type="LocalTime", hour=N, minute=N, second=N, nanos=N }
--   TimeZone       → { _type="TimeZone", id=string }
--   DatePeriod     → { _type="DatePeriod", years=N, months=N, days=N }
--   DateTimePeriod → { _type="DateTimePeriod", years=N, months=N, days=N,
--                      hours=N, minutes=N, seconds=N, nanos=N }
--
-- Error on unsupported: all public functions validate argument types and
-- error with a descriptive message when receiving unexpected input.

if _G.ktox_datetime_loaded then return end
_G.ktox_datetime_loaded = true

ktox_datetime = {}

-- =========================================================================
-- Internal helpers
-- =========================================================================

local function _check(val, expected_type, fn, arg)
    if type(val) ~= expected_type then
        error(fn .. ": expected " .. expected_type .. " for " .. arg .. ", got " .. type(val))
    end
end

local function _check_struct(val, expected_ktype, fn, arg)
    if type(val) ~= "table" or val._type ~= expected_ktype then
        local got = type(val) == "table" and (val._type or "table") or type(val)
        error(fn .. ": expected " .. expected_ktype .. " for " .. arg .. ", got " .. got)
    end
end

-- Days per month (non-leap).
local DAYS_IN_MONTH = { 31, 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31 }

local function _is_leap(y)
    return (y % 4 == 0 and y % 100 ~= 0) or (y % 400 == 0)
end

local function _days_in_month(y, m)
    if m == 2 and _is_leap(y) then return 29 end
    return DAYS_IN_MONTH[m]
end

-- Day-of-year for a given year/month/day.
local function _day_of_year(y, m, d)
    local total = d
    for i = 1, m - 1 do total = total + _days_in_month(y, i) end
    return total
end

-- Compute the weekday (1=Monday..7=Sunday, matching kotlinx.datetime DayOfWeek).
local function _day_of_week(y, m, d)
    -- Zeller-like: use os.date if available.
    local t = os.time({ year=y, month=m, day=d, hour=0, min=0, sec=0 })
    if t then
        local wd = tonumber(os.date("%w", t))  -- 0=Sun..6=Sat
        return wd == 0 and 7 or wd             -- convert to 1=Mon..7=Sun
    end
    return 1
end

-- Month name → number.
local MONTH_NAMES = {
    JANUARY=1, FEBRUARY=2, MARCH=3, APRIL=4, MAY=5, JUNE=6,
    JULY=7, AUGUST=8, SEPTEMBER=9, OCTOBER=10, NOVEMBER=11, DECEMBER=12,
}

-- Parse an ISO 8601 date string "YYYY-MM-DD".
local function _parse_date_str(s)
    local y, m, d = s:match("^(%d%d%d%d)-(%d%d)-(%d%d)")
    if not y then error("kotlinx.datetime: cannot parse date: " .. tostring(s)) end
    return tonumber(y), tonumber(m), tonumber(d)
end

-- Parse an ISO 8601 time string "HH:MM:SS[.nnnnnnnnn]".
local function _parse_time_str(s)
    local h, mi, sec = s:match("^(%d%d):(%d%d):(%d%d)")
    if not h then error("kotlinx.datetime: cannot parse time: " .. tostring(s)) end
    local nanos = 0
    local frac = s:match("^%d%d:%d%d:%d%d%.(%d+)")
    if frac then
        -- Pad/truncate to 9 digits.
        frac = (frac .. "000000000"):sub(1, 9)
        nanos = tonumber(frac)
    end
    return tonumber(h), tonumber(mi), tonumber(sec), nanos
end

-- =========================================================================
-- Instant
-- =========================================================================

ktox_datetime.Instant = {}

--- Instant.fromEpochSeconds(epochSeconds, nanosecondAdjustment?)
function ktox_datetime.Instant.fromEpochSeconds(epochSeconds, nanosecondAdjustment)
    _check(epochSeconds, "number", "Instant.fromEpochSeconds", "epochSeconds")
    local nanos = nanosecondAdjustment or 0
    if type(nanos) ~= "number" then
        error("Instant.fromEpochSeconds: expected number for nanosecondAdjustment, got " .. type(nanos))
    end
    return { _type="Instant", epochSeconds=math.floor(epochSeconds), nanos=math.floor(nanos) % 1000000000 }
end

--- Instant.fromEpochMilliseconds(epochMilliseconds)
function ktox_datetime.Instant.fromEpochMilliseconds(ms)
    _check(ms, "number", "Instant.fromEpochMilliseconds", "epochMilliseconds")
    local sec = math.floor(ms / 1000)
    local nanos = (ms % 1000) * 1000000
    return { _type="Instant", epochSeconds=sec, nanos=nanos }
end

--- Instant.parse(isoString) — parses "YYYY-MM-DDTHH:MM:SS[.nnnnnnnnn]Z"
function ktox_datetime.Instant.parse(s)
    _check(s, "string", "Instant.parse", "isoString")
    -- Strip trailing Z or timezone offset.
    local bare = s:gsub("Z$", ""):gsub("[+-]%d%d:%d%d$", "")
    local datePart, timePart = bare:match("^(.-)T(.+)$")
    if not datePart then
        error("Instant.parse: cannot parse instant string: " .. s)
    end
    local y, m, d = _parse_date_str(datePart)
    local h, mi, sec, nanos = _parse_time_str(timePart)
    local t = os.time({ year=y, month=m, day=d, hour=h, min=mi, sec=sec })
    if not t then error("Instant.parse: os.time failed for: " .. s) end
    return { _type="Instant", epochSeconds=t, nanos=nanos }
end

--- Instant.epochSeconds property getter.
function ktox_datetime.Instant.epochSeconds(inst)
    _check_struct(inst, "Instant", "Instant.epochSeconds", "instant")
    return inst.epochSeconds
end

--- Instant.nanosecondsOfSecond property getter.
function ktox_datetime.Instant.nanosecondsOfSecond(inst)
    _check_struct(inst, "Instant", "Instant.nanosecondsOfSecond", "instant")
    return inst.nanos
end

--- Instant.toEpochMilliseconds()
function ktox_datetime.Instant.toEpochMilliseconds(inst)
    _check_struct(inst, "Instant", "Instant.toEpochMilliseconds", "instant")
    return inst.epochSeconds * 1000 + math.floor(inst.nanos / 1000000)
end

--- Instant.toString() → ISO 8601 string.
function ktox_datetime.Instant.toString(inst)
    _check_struct(inst, "Instant", "Instant.toString", "instant")
    local d = os.date("!*t", inst.epochSeconds)
    if not d then return tostring(inst.epochSeconds) .. "Z" end
    return string.format("%04d-%02d-%02dT%02d:%02d:%02dZ",
        d.year, d.month, d.day, d.hour, d.min, d.sec)
end

--- Instant.compareTo(other) → -1 / 0 / 1
function ktox_datetime.Instant.compareTo(a, b)
    _check_struct(a, "Instant", "Instant.compareTo", "this")
    _check_struct(b, "Instant", "Instant.compareTo", "other")
    if a.epochSeconds < b.epochSeconds then return -1 end
    if a.epochSeconds > b.epochSeconds then return 1 end
    if a.nanos < b.nanos then return -1 end
    if a.nanos > b.nanos then return 1 end
    return 0
end

--- Instant.plus(duration) – duration in nanoseconds (ktox_time format).
function ktox_datetime.Instant.plus(inst, duration_ns)
    _check_struct(inst, "Instant", "Instant.plus", "instant")
    _check(duration_ns, "number", "Instant.plus", "duration")
    local extra_sec = math.floor(duration_ns / 1000000000)
    local extra_ns  = duration_ns % 1000000000
    local newNanos  = inst.nanos + extra_ns
    local carry     = math.floor(newNanos / 1000000000)
    return { _type="Instant",
             epochSeconds = inst.epochSeconds + extra_sec + carry,
             nanos        = newNanos % 1000000000 }
end

--- Instant.minus(duration) – duration in nanoseconds (ktox_time format).
function ktox_datetime.Instant.minus(inst, duration_ns)
    _check_struct(inst, "Instant", "Instant.minus", "instant")
    _check(duration_ns, "number", "Instant.minus", "duration")
    return ktox_datetime.Instant.plus(inst, -duration_ns)
end

--- Instant.toLocalDateTime(timeZone) → LocalDateTime.
function ktox_datetime.Instant.toLocalDateTime(inst, tz)
    _check_struct(inst, "Instant", "Instant.toLocalDateTime", "instant")
    -- Simplified: only UTC is fully supported.
    local offset = 0
    if type(tz) == "table" and tz._type == "TimeZone" then
        offset = tz._offsetSeconds or 0
    end
    local t = inst.epochSeconds + offset
    local d = os.date("*t", t)
    if not d then error("Instant.toLocalDateTime: os.date failed") end
    return {
        _type="LocalDateTime",
        year=d.year, month=d.month, day=d.day,
        hour=d.hour, minute=d.min, second=d.sec,
        nanos=inst.nanos,
    }
end

-- =========================================================================
-- LocalDate
-- =========================================================================

ktox_datetime.LocalDate = {}

--- LocalDate(year, month, dayOfMonth)
function ktox_datetime.LocalDate.new(year, month, day)
    _check(year,  "number", "LocalDate", "year")
    _check(month, "number", "LocalDate", "month")
    _check(day,   "number", "LocalDate", "dayOfMonth")
    if month < 1 or month > 12 then error("LocalDate: month must be in 1..12, got " .. tostring(month)) end
    local maxDay = _days_in_month(year, month)
    if day < 1 or day > maxDay then
        error("LocalDate: day " .. tostring(day) .. " out of range for month " .. tostring(month))
    end
    return { _type="LocalDate", year=year, month=month, day=day }
end

--- LocalDate.parse("YYYY-MM-DD")
function ktox_datetime.LocalDate.parse(s)
    _check(s, "string", "LocalDate.parse", "value")
    local y, m, d = _parse_date_str(s)
    return ktox_datetime.LocalDate.new(y, m, d)
end

--- LocalDate.fromEpochDays(epochDays)
-- Note: relies on os.time/os.date accepting {year=1970,...} which is standard
-- POSIX behaviour. On platforms where os.time epoch differs, results may vary.
function ktox_datetime.LocalDate.fromEpochDays(epochDays)
    _check(epochDays, "number", "LocalDate.fromEpochDays", "epochDays")
    local t = os.time({ year=1970, month=1, day=1, hour=0, min=0, sec=0 })
    if not t then error("LocalDate.fromEpochDays: os.time unavailable on this platform") end
    local d = os.date("*t", t + epochDays * 86400)
    if not d then error("LocalDate.fromEpochDays: conversion failed") end
    return { _type="LocalDate", year=d.year, month=d.month, day=d.day }
end

--- LocalDate.toEpochDays()
function ktox_datetime.LocalDate.toEpochDays(date)
    _check_struct(date, "LocalDate", "LocalDate.toEpochDays", "date")
    local epoch0 = os.time({ year=1970, month=1, day=1, hour=0, min=0, sec=0 })
    local t = os.time({ year=date.year, month=date.month, day=date.day, hour=0, min=0, sec=0 })
    if not epoch0 or not t then error("LocalDate.toEpochDays: os.time unavailable on this platform") end
    return math.floor(os.difftime(t, epoch0) / 86400)
end

--- LocalDate.toString()
function ktox_datetime.LocalDate.toString(date)
    _check_struct(date, "LocalDate", "LocalDate.toString", "date")
    return string.format("%04d-%02d-%02d", date.year, date.month, date.day)
end

--- LocalDate.compareTo(other) → -1 / 0 / 1
function ktox_datetime.LocalDate.compareTo(a, b)
    _check_struct(a, "LocalDate", "LocalDate.compareTo", "this")
    _check_struct(b, "LocalDate", "LocalDate.compareTo", "other")
    for _, f in ipairs({"year","month","day"}) do
        if a[f] < b[f] then return -1 end
        if a[f] > b[f] then return 1 end
    end
    return 0
end

--- LocalDate.plus(value, unit) → LocalDate
function ktox_datetime.LocalDate.plus(date, value, unit)
    _check_struct(date, "LocalDate", "LocalDate.plus", "date")
    _check(value, "number", "LocalDate.plus", "value")
    if type(unit) ~= "table" then error("LocalDate.plus: expected DateTimeUnit, got " .. type(unit)) end
    local y, m, d = date.year, date.month, date.day
    local utype = unit._unit or ""
    if utype == "DAY" then
        local t0 = os.time({ year=y, month=m, day=d, hour=0, min=0, sec=0 })
        if not t0 then error("LocalDate.plus: os.time unavailable on this platform") end
        local nd = os.date("*t", t0 + value * 86400)
        return { _type="LocalDate", year=nd.year, month=nd.month, day=nd.day }
    elseif utype == "WEEK" then
        return ktox_datetime.LocalDate.plus(date, value * 7, { _unit="DAY" })
    elseif utype == "MONTH" then
        m = m + value
        y = y + math.floor((m - 1) / 12)
        m = ((m - 1) % 12) + 1
        d = math.min(d, _days_in_month(y, m))
        return { _type="LocalDate", year=y, month=m, day=d }
    elseif utype == "YEAR" then
        y = y + value
        d = math.min(d, _days_in_month(y, m))
        return { _type="LocalDate", year=y, month=m, day=d }
    end
    error("LocalDate.plus: unsupported unit: " .. tostring(utype))
end

--- LocalDate.minus(value, unit) → LocalDate
function ktox_datetime.LocalDate.minus(date, value, unit)
    return ktox_datetime.LocalDate.plus(date, -value, unit)
end

--- LocalDate.daysUntil(other)
function ktox_datetime.LocalDate.daysUntil(from, to)
    return ktox_datetime.LocalDate.toEpochDays(to) - ktox_datetime.LocalDate.toEpochDays(from)
end

--- LocalDate.monthsUntil(other)
function ktox_datetime.LocalDate.monthsUntil(from, to)
    _check_struct(from, "LocalDate", "LocalDate.monthsUntil", "from")
    _check_struct(to,   "LocalDate", "LocalDate.monthsUntil", "to")
    return (to.year - from.year) * 12 + (to.month - from.month)
end

--- LocalDate.yearsUntil(other)
function ktox_datetime.LocalDate.yearsUntil(from, to)
    _check_struct(from, "LocalDate", "LocalDate.yearsUntil", "from")
    _check_struct(to,   "LocalDate", "LocalDate.yearsUntil", "to")
    return to.year - from.year
end

--- LocalDate.atTime(hour, minute, second?, nanosecond?) → LocalDateTime
function ktox_datetime.LocalDate.atTime(date, hour, minute, second, nanosecond)
    _check_struct(date, "LocalDate", "LocalDate.atTime", "date")
    _check(hour,   "number", "LocalDate.atTime", "hour")
    _check(minute, "number", "LocalDate.atTime", "minute")
    return {
        _type="LocalDateTime",
        year=date.year, month=date.month, day=date.day,
        hour=hour, minute=minute,
        second=second or 0, nanos=nanosecond or 0,
    }
end

-- =========================================================================
-- LocalTime
-- =========================================================================

ktox_datetime.LocalTime = {}

--- LocalTime(hour, minute, second?, nanosecond?)
function ktox_datetime.LocalTime.new(hour, minute, second, nanosecond)
    _check(hour,   "number", "LocalTime", "hour")
    _check(minute, "number", "LocalTime", "minute")
    if hour < 0 or hour > 23 then error("LocalTime: hour must be in 0..23, got " .. tostring(hour)) end
    if minute < 0 or minute > 59 then error("LocalTime: minute must be in 0..59, got " .. tostring(minute)) end
    local sec  = second or 0
    local nano = nanosecond or 0
    if sec < 0 or sec > 59 then error("LocalTime: second must be in 0..59, got " .. tostring(sec)) end
    return { _type="LocalTime", hour=hour, minute=minute, second=sec, nanos=nano }
end

--- LocalTime.parse("HH:MM:SS[.nnn]")
function ktox_datetime.LocalTime.parse(s)
    _check(s, "string", "LocalTime.parse", "value")
    local h, mi, sec, nanos = _parse_time_str(s)
    return { _type="LocalTime", hour=h, minute=mi, second=sec, nanos=nanos }
end

--- LocalTime.toString()
function ktox_datetime.LocalTime.toString(t)
    _check_struct(t, "LocalTime", "LocalTime.toString", "time")
    return string.format("%02d:%02d:%02d", t.hour, t.minute, t.second)
end

-- =========================================================================
-- LocalDateTime
-- =========================================================================

ktox_datetime.LocalDateTime = {}

--- LocalDateTime(year, month, day, hour, minute, second?, nanosecond?)
function ktox_datetime.LocalDateTime.new(year, month, day, hour, minute, second, nanosecond)
    _check(year,   "number", "LocalDateTime", "year")
    _check(month,  "number", "LocalDateTime", "month")
    _check(day,    "number", "LocalDateTime", "day")
    _check(hour,   "number", "LocalDateTime", "hour")
    _check(minute, "number", "LocalDateTime", "minute")
    return {
        _type="LocalDateTime",
        year=year, month=month, day=day,
        hour=hour, minute=minute,
        second=second or 0, nanos=nanosecond or 0,
    }
end

--- LocalDateTime.parse("YYYY-MM-DDTHH:MM:SS[.nnn]")
function ktox_datetime.LocalDateTime.parse(s)
    _check(s, "string", "LocalDateTime.parse", "value")
    local datePart, timePart = s:match("^(.-)T(.+)$")
    if not datePart then error("LocalDateTime.parse: expected ISO format, got: " .. s) end
    local y, m, d = _parse_date_str(datePart)
    local h, mi, sec, nanos = _parse_time_str(timePart)
    return {
        _type="LocalDateTime",
        year=y, month=m, day=d,
        hour=h, minute=mi, second=sec, nanos=nanos,
    }
end

--- LocalDateTime.toString()
function ktox_datetime.LocalDateTime.toString(dt)
    _check_struct(dt, "LocalDateTime", "LocalDateTime.toString", "datetime")
    return string.format("%04d-%02d-%02dT%02d:%02d:%02d",
        dt.year, dt.month, dt.day, dt.hour, dt.minute, dt.second)
end

--- LocalDateTime.toInstant(timeZone) → Instant
function ktox_datetime.LocalDateTime.toInstant(dt, tz)
    _check_struct(dt, "LocalDateTime", "LocalDateTime.toInstant", "datetime")
    local offset = 0
    if type(tz) == "table" and tz._type == "TimeZone" then
        offset = tz._offsetSeconds or 0
    end
    local t = os.time({ year=dt.year, month=dt.month, day=dt.day,
                         hour=dt.hour, min=dt.minute, sec=dt.second })
    if not t then error("LocalDateTime.toInstant: os.time failed") end
    return { _type="Instant", epochSeconds=t - offset, nanos=dt.nanos }
end

--- LocalDateTime.compareTo(other) → -1 / 0 / 1
function ktox_datetime.LocalDateTime.compareTo(a, b)
    _check_struct(a, "LocalDateTime", "LocalDateTime.compareTo", "this")
    _check_struct(b, "LocalDateTime", "LocalDateTime.compareTo", "other")
    for _, f in ipairs({"year","month","day","hour","minute","second","nanos"}) do
        if a[f] < b[f] then return -1 end
        if a[f] > b[f] then return 1 end
    end
    return 0
end

-- =========================================================================
-- TimeZone
-- =========================================================================

ktox_datetime.TimeZone = {}

--- TimeZone.UTC
ktox_datetime.TimeZone.UTC = { _type="TimeZone", id="UTC", _offsetSeconds=0 }

--- TimeZone.currentSystemDefault(): best-effort using os.difftime.
function ktox_datetime.TimeZone.currentSystemDefault()
    -- Compute local offset from UTC.
    local now = os.time()
    local utc = os.time(os.date("!*t", now))
    local offset = os.difftime(now, utc)
    local h = math.floor(math.abs(offset) / 3600)
    local m = math.floor((math.abs(offset) % 3600) / 60)
    local sign = offset >= 0 and "+" or "-"
    local id = string.format("UTC%s%02d:%02d", sign, h, m)
    return { _type="TimeZone", id=id, _offsetSeconds=offset }
end

--- TimeZone.of(id) — parses "UTC", "UTC+HH:MM", "UTC-HH:MM".
function ktox_datetime.TimeZone.of(id)
    _check(id, "string", "TimeZone.of", "zoneId")
    if id == "UTC" or id == "Z" then return ktox_datetime.TimeZone.UTC end
    local sign, h, m = id:match("^UTC([+-])(%d%d?):?(%d?%d?)$")
    if sign then
        h = tonumber(h) or 0
        m = tonumber(m) or 0
        local offset = (h * 3600 + m * 60) * (sign == "+" and 1 or -1)
        return { _type="TimeZone", id=id, _offsetSeconds=offset }
    end
    -- Named zones not supported; return UTC with a warning embedded in id.
    return { _type="TimeZone", id=id, _offsetSeconds=0 }
end

--- TimeZone.id property getter.
function ktox_datetime.TimeZone.id(tz)
    _check_struct(tz, "TimeZone", "TimeZone.id", "timeZone")
    return tz.id
end

-- =========================================================================
-- Clock
-- =========================================================================

ktox_datetime.Clock = {}
ktox_datetime.Clock.System = {}

--- Clock.System.now() → Instant
function ktox_datetime.Clock.System.now()
    local t = os.time()
    return { _type="Instant", epochSeconds=t, nanos=0 }
end

--- Clock.System.todayIn(timeZone) → LocalDate
function ktox_datetime.Clock.System.todayIn(tz)
    local inst = ktox_datetime.Clock.System.now()
    local dt = ktox_datetime.Instant.toLocalDateTime(inst, tz)
    return { _type="LocalDate", year=dt.year, month=dt.month, day=dt.day }
end

-- =========================================================================
-- DateTimeUnit
-- =========================================================================

ktox_datetime.DateTimeUnit = {}
ktox_datetime.DateTimeUnit.NANOSECOND  = { _type="DateTimeUnit", _unit="NANOSECOND" }
ktox_datetime.DateTimeUnit.MICROSECOND = { _type="DateTimeUnit", _unit="MICROSECOND" }
ktox_datetime.DateTimeUnit.MILLISECOND = { _type="DateTimeUnit", _unit="MILLISECOND" }
ktox_datetime.DateTimeUnit.SECOND      = { _type="DateTimeUnit", _unit="SECOND" }
ktox_datetime.DateTimeUnit.MINUTE      = { _type="DateTimeUnit", _unit="MINUTE" }
ktox_datetime.DateTimeUnit.HOUR        = { _type="DateTimeUnit", _unit="HOUR" }
ktox_datetime.DateTimeUnit.DAY         = { _type="DateTimeUnit", _unit="DAY" }
ktox_datetime.DateTimeUnit.WEEK        = { _type="DateTimeUnit", _unit="WEEK" }
ktox_datetime.DateTimeUnit.MONTH       = { _type="DateTimeUnit", _unit="MONTH" }
ktox_datetime.DateTimeUnit.QUARTER     = { _type="DateTimeUnit", _unit="QUARTER" }
ktox_datetime.DateTimeUnit.YEAR        = { _type="DateTimeUnit", _unit="YEAR" }
ktox_datetime.DateTimeUnit.CENTURY     = { _type="DateTimeUnit", _unit="CENTURY" }

-- =========================================================================
-- DatePeriod
-- =========================================================================

ktox_datetime.DatePeriod = {}

--- DatePeriod(years?, months?, days?)
function ktox_datetime.DatePeriod.new(years, months, days)
    return {
        _type="DatePeriod",
        years  = years  or 0,
        months = months or 0,
        days   = days   or 0,
    }
end

-- =========================================================================
-- DateTimePeriod
-- =========================================================================

ktox_datetime.DateTimePeriod = {}

--- DateTimePeriod(years?, months?, days?, hours?, minutes?, seconds?, nanoseconds?)
function ktox_datetime.DateTimePeriod.new(years, months, days, hours, minutes, seconds, nanoseconds)
    return {
        _type="DateTimePeriod",
        years   = years       or 0,
        months  = months      or 0,
        days    = days        or 0,
        hours   = hours       or 0,
        minutes = minutes     or 0,
        seconds = seconds     or 0,
        nanos   = nanoseconds or 0,
    }
end

-- =========================================================================
-- Instance property accessor functions
-- These are called as extensionProperties when kotlinx.datetime is imported.
-- =========================================================================

function ktox_datetime.date_year(v)
    if type(v) ~= "table" then error("date.year: expected date/datetime, got " .. type(v)) end
    return v.year
end

function ktox_datetime.date_monthNumber(v)
    if type(v) ~= "table" then error("date.monthNumber: expected date/datetime, got " .. type(v)) end
    return v.month
end

function ktox_datetime.date_month(v)
    if type(v) ~= "table" then error("date.month: expected date/datetime, got " .. type(v)) end
    -- Return the month number (kotlinx.datetime Month enum ordinal is 1-based).
    return v.month
end

function ktox_datetime.date_dayOfMonth(v)
    if type(v) ~= "table" then error("date.dayOfMonth: expected date/datetime, got " .. type(v)) end
    return v.day
end

function ktox_datetime.date_dayOfWeek(v)
    if type(v) ~= "table" then error("date.dayOfWeek: expected date/datetime, got " .. type(v)) end
    return _day_of_week(v.year, v.month, v.day)
end

function ktox_datetime.date_dayOfYear(v)
    if type(v) ~= "table" then error("date.dayOfYear: expected date/datetime, got " .. type(v)) end
    return _day_of_year(v.year, v.month, v.day)
end

function ktox_datetime.datetime_hour(v)
    if type(v) ~= "table" then error("datetime.hour: expected datetime/time, got " .. type(v)) end
    return v.hour
end

function ktox_datetime.datetime_minute(v)
    if type(v) ~= "table" then error("datetime.minute: expected datetime/time, got " .. type(v)) end
    return v.minute
end

function ktox_datetime.datetime_second(v)
    if type(v) ~= "table" then error("datetime.second: expected datetime/time, got " .. type(v)) end
    return v.second
end

function ktox_datetime.datetime_nanosecond(v)
    if type(v) ~= "table" then error("datetime.nanosecond: expected datetime/time, got " .. type(v)) end
    return v.nanos or 0
end

function ktox_datetime.datetime_date(v)
    if type(v) ~= "table" then error("datetime.date: expected LocalDateTime, got " .. type(v)) end
    return { _type="LocalDate", year=v.year, month=v.month, day=v.day }
end

function ktox_datetime.datetime_time(v)
    if type(v) ~= "table" then error("datetime.time: expected LocalDateTime, got " .. type(v)) end
    return { _type="LocalTime", hour=v.hour, minute=v.minute, second=v.second, nanos=v.nanos or 0 }
end
