-- package: com.example.math

require("ktox-lib")
ktox_sourcemap_traceback(debug and debug.getinfo and (debug.getinfo(1) or {}).short_src or "", {["1"]=1,["2"]=1,["3"]=1,["4"]=1,["5"]=1,["6"]=9,["7"]=9,["8"]=9,["9"]=9,["10"]=9,["11"]=9,["12"]=9,["13"]=9,["14"]=10,["15"]=10,["16"]=10,["17"]=10,["18"]=11,["19"]=11,["20"]=11,["21"]=11,["22"]=11})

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


