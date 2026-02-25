-- package: com.example.features

ControlFlowDemo = {}
ControlFlowDemo.__index = ControlFlowDemo

function ControlFlowDemo:new()
    local self = setmetatable({}, ControlFlowDemo)
    return self
end


function demoControlFlow()
    local sum = 0
    for i = 1, 5 do
        sum = sum + i
    end
    local x = 10
    while x > 5 do
        x = x - 1
    end
    local result = (sum == 15 and sum + x or 0)
    return result
end

function demoRanges()
    local total = 0
    for i = 0, 5 - 1 do
        total = total + i
    end
    for i = 5, 1, -1 do
        total = total + i
    end
    for i = 0, 4, 2 do
        total = total + i
    end
    local lo = 1
    local hi = 3
    for i = lo, hi do
        total = total + i
    end
    return total
end

function demoStringTemplate()
    local lang = "Lua"
    local version = 5
    return "Running on " .. tostring(lang) .. " " .. tostring(version + 0)
end

