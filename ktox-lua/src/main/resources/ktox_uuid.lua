-- ktox_uuid.lua
-- Lua runtime support for kotlin.uuid transpilation.
-- Generates version-4 (random) UUIDs using Lua's math.random.
--
-- All functions are exposed as fields of the ktox_uuid table.

if _G.ktox_uuid_loaded then return end
_G.ktox_uuid_loaded = true

ktox_uuid = {}

-- Uuid.NIL: the Uuid whose bits are all zero.
ktox_uuid.NIL = "00000000-0000-0000-0000-000000000000"

-- -------------------------------------------------------------------------
-- Internal helpers
-- -------------------------------------------------------------------------

-- _hex(n, digits): formats n as a zero-padded lowercase hex string of `digits` characters.
local function _hex(n, digits)
    return string.format("%0" .. digits .. "x", n)
end

-- _randomByte(): returns a random byte (0–255).
local function _randomByte()
    return math.random(0, 255)
end

-- -------------------------------------------------------------------------
-- Uuid.random(): generate a random UUID (version 4, variant 1).
-- Format: xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx
-- -------------------------------------------------------------------------

function ktox_uuid.random()
    local b = {}
    for i = 1, 16 do b[i] = _randomByte() end
    -- Set version 4 (bits 4-7 of byte 7 = 0100) and variant 1 (bits 6-7 of byte 9 = 10xx), in arithmetic every lua
    -- loads: `&` and `|` are Lua 5.3's, and LuaJIT - the VM Dota runs - refused the whole file.
    b[7] = (b[7] % 16) + 64
    b[9] = (b[9] % 64) + 128
    return string.format(
        "%s%s%s%s-%s%s-%s%s-%s%s-%s%s%s%s%s%s",
        _hex(b[1], 2), _hex(b[2], 2), _hex(b[3], 2), _hex(b[4], 2),
        _hex(b[5], 2), _hex(b[6], 2),
        _hex(b[7], 2), _hex(b[8], 2),
        _hex(b[9], 2), _hex(b[10], 2),
        _hex(b[11], 2), _hex(b[12], 2), _hex(b[13], 2),
        _hex(b[14], 2), _hex(b[15], 2), _hex(b[16], 2)
    )
end

-- -------------------------------------------------------------------------
-- Uuid.parse(uuidString): parse a UUID string and return it (validated).
-- Errors on malformed input.
-- -------------------------------------------------------------------------

function ktox_uuid.parse(s)
    if type(s) ~= "string" then
        error("Uuid.parse: expected string, got " .. type(s))
    end
    -- Validate UUID format: 8-4-4-4-12 hex digits separated by dashes.
    if not s:match("^%x%x%x%x%x%x%x%x%-%x%x%x%x%-%x%x%x%x%-%x%x%x%x%-%x%x%x%x%x%x%x%x%x%x%x%x$") then
        error("Uuid.parse: invalid UUID string: " .. tostring(s))
    end
    -- Kotlin reads either case and a Uuid prints in lower case: the text IS the value here, so one Uuid has one text.
    return s:lower()
end

-- -------------------------------------------------------------------------
-- Uuid.parseOrNull(uuidString): parse a UUID string, or return nil on error.
-- -------------------------------------------------------------------------

function ktox_uuid.parseOrNull(s)
    if type(s) ~= "string" then return nil end
    if not s:match("^%x%x%x%x%x%x%x%x%-%x%x%x%x%-%x%x%x%x%-%x%x%x%x%-%x%x%x%x%x%x%x%x%x%x%x%x$") then
        return nil
    end
    return s:lower()
end

-- -------------------------------------------------------------------------
-- uuid.toString(): already a string in Lua; returns it unchanged.
-- -------------------------------------------------------------------------

function ktox_uuid.toString(uuid)
    if type(uuid) ~= "string" then
        error("Uuid.toString: expected string (uuid), got " .. type(uuid))
    end
    return uuid
end
