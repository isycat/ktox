-- package: com.example.math

require("ktox-lib")
ktox_sourcemap_traceback(debug and debug.getinfo and (debug.getinfo(1) or {}).short_src or "", "math/Calculator.kt", {["1-33"]=1}, "com.example.math")

---@class Calculator
Calculator = {}
Calculator.__index = Calculator

function Calculator:new()
    local self = setmetatable({}, Calculator)
    return self
end

---@param a number
---@param b number
---@return number
function Calculator:add(a, b)
    return a + b
end

---@param a number
---@param b number
---@return number
function Calculator:multiply(a, b)
    return a * b
end

function Calculator:toString()
    return "com.example.math.Calculator"
end
Calculator.__tostring = function(a) return a:toString() end

