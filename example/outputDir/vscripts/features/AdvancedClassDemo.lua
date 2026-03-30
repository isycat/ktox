-- package: com.example.features

require("ktox-lib")
ktox_sourcemap_traceback(debug and debug.getinfo and (debug.getinfo(1) or {}).short_src or "", "features/AdvancedClassDemo.kt", {["1-46"]=1,["47"]=37,["48-51"]=38,["52-104"]=42,["105"]=59,["106"]=60,["107-111"]=61,["112"]=65,["113"]=66,["114"]=67,["115-119"]=68,["120"]=72,["121"]=73,["122"]=74,["123"]=75,["124-126"]=76}, "com.example.features")

---@class Config
---@field host string
---@field port number
Config = {}
Config.__index = Config

function Config:new(host, port)
    local self = setmetatable({}, Config)
    self.host = host
    self.port = port
    return self
end

Config.DEFAULT_PORT = 8080

---@return Config
function Config.default()
    return Config:new("localhost", 8080)
end

---@param host string
---@param port number
---@return Config
function Config.custom(host, port)
    return Config:new(host, port)
end

function Config:toString()
    return "com.example.features.Config"
end
Config.__tostring = function(a) return a:toString() end

EventLog = {}

EventLog.count = 0

EventLog.prefix = "LOG"

---@param msg string
---@return string
function EventLog.record(msg)
    EventLog.count = EventLog.count + 1
    return tostring(EventLog.prefix) .. "\[" .. tostring(EventLog.count) .. "\]: " .. tostring(msg)
end

function EventLog.reset()
    EventLog.count = 0
end


---@class Vector2
---@field x number
---@field y number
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

---@class AdvancedClassDemo
AdvancedClassDemo = {}
AdvancedClassDemo.__index = AdvancedClassDemo

function AdvancedClassDemo:new()
    local self = setmetatable({}, AdvancedClassDemo)
    return self
end

function AdvancedClassDemo:toString()
    return "com.example.features.AdvancedClassDemo"
end
AdvancedClassDemo.__tostring = function(a) return a:toString() end

---@return string
function demoCompanion()
    local cfg = Config.default()
    local custom = Config.custom("example.com", 443)
    return tostring(cfg.host) .. ":" .. tostring(cfg.port) .. " / " .. tostring(custom.host) .. ":" .. tostring(custom.port)
end

---@return string
function demoSingleton()
    EventLog.reset()
    local a = EventLog.record("start")
    local b = EventLog.record("end")
    return tostring(a) .. " | " .. tostring(b)
end

---@return string
function demoDataClass()
    local v1 = Vector2:new(1, 2)
    local v2 = v1:copy(3, 2)
    local x = v2:component1()
    local y = v2:component2()
    return tostring(v1) .. " / " .. tostring(v2) .. " / " .. tostring(x) .. ":" .. tostring(y)
end

