-- package: com.example.features

require("ktox-lib")
ktox_sourcemap_traceback(debug and debug.getinfo and (debug.getinfo(1) or {}).short_src or "", "features/ControlFlowDemo.kt", {["1-21"]=1,["22"]=17,["23"]=18,["24-25"]=19,["26"]=21,["27"]=22,["28-29"]=23,["30"]=26,["31-35"]=32,["36"]=37,["37"]=39,["38-39"]=40,["40"]=43,["41-42"]=44,["43"]=47,["44-45"]=48,["46"]=51,["47"]=52,["48"]=53,["49-50"]=54,["51-55"]=56,["56"]=60,["57"]=61,["58-60"]=62}, "com.example.features")

---@class ControlFlowDemo
ControlFlowDemo = {}
ControlFlowDemo.__index = ControlFlowDemo

function ControlFlowDemo:new()
    local self = setmetatable({}, ControlFlowDemo)
    return self
end

function ControlFlowDemo:toString()
    return "com.example.features.ControlFlowDemo"
end
ControlFlowDemo.__tostring = function(a) return a:toString() end

---@return number
function demoControlFlow()
    local sum = 0
    for i = 1, 5 do
        sum = ktox_plusAssign(sum, i)
    end
    local x = 10
    while x > 5 do
        x = x - 1
    end
    local result = (sum == 15 and sum + x or 0)
    return result
end

---@return number
function demoRanges()
    local total = 0
    for i = 0, 5 - 1 do
        total = ktox_plusAssign(total, i)
    end
    for i = 5, 1, -1 do
        total = ktox_plusAssign(total, i)
    end
    for i = 0, 4, 2 do
        total = ktox_plusAssign(total, i)
    end
    local lo = 1
    local hi = 3
    for i = lo, hi do
        total = ktox_plusAssign(total, i)
    end
    return total
end

---@return string
function demoStringTemplate()
    local lang = "Lua"
    local version = 5
    return "Running on " .. tostring(lang) .. " " .. tostring(version + 0)
end

