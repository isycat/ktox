-- package: com.example.features

require("ktox-lib")
ktox_sourcemap_traceback(debug and debug.getinfo and (debug.getinfo(1) or {}).short_src or "", "features/Vector2Demo.kt", {["1-35"]=1,["36"]=27,["37"]=28,["38"]=29,["39-41"]=30}, "com.example.features")

---@class FPoint
---@field x number
---@field y number
FPoint = {}
FPoint.__index = FPoint
FPoint.__add = function(a, b) return a:plus(b) end
FPoint.__tostring = function(a) return a:toString() end

function FPoint:new(x, y)
    local self = setmetatable({}, FPoint)
    self.x = x
    self.y = y
    return self
end

---@param other FPoint
---@return FPoint
function FPoint:plus(other)
    return FPoint(self.x + other.x, self.y + other.y)
end

---@return string
function FPoint:toString()
    return "FPoint(" .. tostring(self.x) .. ", " .. tostring(self.y) .. ")"
end


setmetatable(FPoint, {__call = function(cls, ...) return cls:new(...) end})
---@return string
function demoCallConstructorClass()
    local a = FPoint(1.0, 2.0)
    local b = FPoint(3.0, 4.0)
    local c = a + b
    return c:toString()
end

