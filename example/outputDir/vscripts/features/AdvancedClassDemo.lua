-- package: com.example.features

require("ktox-lib")
ktox_sourcemap_traceback(debug and debug.getinfo and (debug.getinfo(1) or {}).short_src or "", {["1"]=1,["2"]=1,["3"]=1,["4"]=1,["5"]=1,["6"]=13,["7"]=13,["8"]=13,["9"]=13,["10"]=13,["11"]=13,["12"]=13,["13"]=13,["14"]=13,["15"]=13,["16"]=15,["17"]=15,["18"]=16,["19"]=16,["20"]=16,["21"]=16,["22"]=17,["23"]=17,["24"]=17,["25"]=17,["26"]=17,["27"]=24,["28"]=24,["29"]=25,["30"]=25,["31"]=26,["32"]=26,["33"]=28,["34"]=29,["35"]=30,["36"]=30,["37"]=30,["38"]=33,["39"]=34,["40"]=34,["41"]=34,["42"]=34,["43"]=41,["44"]=41,["45"]=41,["46"]=41,["47"]=41,["48"]=41,["49"]=41,["50"]=41,["51"]=41,["52"]=41,["53"]=41,["54"]=41,["55"]=41,["56"]=41,["57"]=41,["58"]=41,["59"]=41,["60"]=41,["61"]=41,["62"]=41,["63"]=41,["64"]=41,["65"]=41,["66"]=41,["67"]=41,["68"]=41,["69"]=41,["70"]=41,["71"]=41,["72"]=41,["73"]=41,["74"]=41,["75"]=41,["76"]=41,["77"]=41,["78"]=43,["79"]=43,["80"]=43,["81"]=43,["82"]=43,["83"]=43,["84"]=43,["85"]=43,["86"]=43,["87"]=47,["88"]=48,["89"]=49,["90"]=50,["91"]=50,["92"]=50,["93"]=53,["94"]=54,["95"]=55,["96"]=56,["97"]=57,["98"]=57,["99"]=57,["100"]=60,["101"]=61,["102"]=62,["103"]=63,["104"]=64,["105"]=65,["106"]=65,["107"]=65})

Config = {}
Config.__index = Config

function Config:new(host, port)
    local self = setmetatable({}, Config)
    self.host = host
    self.port = port
    return self
end

Config.DEFAULT_PORT = 8080

function Config.default()
    return Config:new("localhost", 8080)
end

function Config.custom(host, port)
    return Config:new(host, port)
end


EventLog = {}

EventLog.count = 0

EventLog.prefix = "LOG"

function EventLog.record(msg)
    EventLog.count = EventLog.count + 1
    return tostring(EventLog.prefix) .. "[" .. tostring(EventLog.count) .. "]: " .. tostring(msg)
end

function EventLog.reset()
    EventLog.count = 0
end


Vector2 = {}
Vector2.__index = Vector2

function Vector2:new(x, y)
    local self = setmetatable({}, Vector2)
    self.x = x
    self.y = y
    return self
end

function Vector2:equals(other)
    return self.x == other.x and self.y == other.y
end
Vector2.__eq = function(a, b) return a:equals(b) end

function Vector2:toString()
    return "Vector2(" .. "x=" .. tostring(self.x) .. ", " .. "y=" .. tostring(self.y) .. ")"
end
Vector2.__tostring = function(a) return a:toString() end

function Vector2:copy(x, y)
    if x == nil then x = self.x end
    if y == nil then y = self.y end
    return Vector2:new(x, y)
end

function Vector2:component1()
    return self.x
end

function Vector2:component2()
    return self.y
end


AdvancedClassDemo = {}
AdvancedClassDemo.__index = AdvancedClassDemo

function AdvancedClassDemo:new()
    local self = setmetatable({}, AdvancedClassDemo)
    return self
end


function demoCompanion()
    local cfg = Config.default()
    local custom = Config.custom("example.com", 443)
    return tostring(cfg.host) .. ":" .. tostring(cfg.port) .. " / " .. tostring(custom.host) .. ":" .. tostring(custom.port)
end

function demoSingleton()
    EventLog.reset()
    local a = EventLog.record("start")
    local b = EventLog.record("end")
    return tostring(a) .. " | " .. tostring(b)
end

function demoDataClass()
    local v1 = Vector2:new(1, 2)
    local v2 = v1:copy(3, 2)
    local x = v2:component1()
    local y = v2:component2()
    return tostring(v1) .. " / " .. tostring(v2) .. " / " .. tostring(x) .. ":" .. tostring(y)
end

