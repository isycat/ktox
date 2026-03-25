-- package: com.example.features

require("ktox-lib")
ktox_sourcemap_traceback(debug and debug.getinfo and (debug.getinfo(1) or {}).short_src or "", "features/ControlFlowDemo.kt", {["1-17"]=1,["18"]=17,["19"]=18,["20-21"]=19,["22"]=21,["23"]=22,["24-25"]=23,["26"]=26,["27-31"]=27,["32"]=32,["33"]=34,["34-35"]=35,["36"]=38,["37-38"]=39,["39"]=42,["40-41"]=43,["42"]=46,["43"]=47,["44"]=48,["45-46"]=49,["47-51"]=51,["52"]=55,["53"]=56,["54-56"]=57}, "com.example.features")

---@class ControlFlowDemo
ControlFlowDemo = {}
ControlFlowDemo.__index = ControlFlowDemo

function ControlFlowDemo:new()
    local self = setmetatable({}, ControlFlowDemo)
    return self
end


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

