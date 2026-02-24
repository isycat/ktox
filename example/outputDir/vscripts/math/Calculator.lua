-- package: com.example.math

Calculator = {}
Calculator.__index = Calculator

function Calculator:new()
    local self = setmetatable({}, Calculator)
    return self
end

function Calculator:add(a, b)
    return a + b
end

function Calculator:multiply(a, b)
    return a * b
end


