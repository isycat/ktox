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

function demoStringTemplate()
    local lang = "Lua"
    local version = 5
    return "Running on " .. tostring(lang) .. " " .. tostring(version + 0)
end

