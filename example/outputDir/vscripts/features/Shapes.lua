-- package: com.example.features

require("ktox-lib")
ktox_sourcemap_traceback(debug and debug.getinfo and (debug.getinfo(1) or {}).short_src or "", "features/Shapes.kt", {["1-5"]=1,["6-11"]=14,["12-18"]=16,["19-27"]=20,["28-32"]=22,["33-37"]=24,["38"]=27,["39"]=28,["40"]=29,["41-42"]=30,["43-44"]=31,["45-46"]=32,["47-48"]=33,["49-52"]=35,["53-69"]=39,["70-82"]=48,["83"]=56,["84"]=57,["85"]=58,["86-87"]=59,["88-89"]=60,["90-91"]=61,["92-93"]=62,["94-97"]=64,["98"]=68,["99"]=69,["100"]=70,["101-102"]=71,["103-104"]=72,["105-106"]=73,["107-108"]=74,["109-112"]=76})

local Color = {}

Color.RED = "RED"
Color.GREEN = "GREEN"
Color.BLUE = "BLUE"

ShapeRegistry = {}

function ShapeRegistry.getDefaultColor()
    return "RED"
end


Shapes = {}
Shapes.__index = Shapes

function Shapes:new()
    local self = setmetatable({}, Shapes)
    return self
end


function demoEnum()
    return Color.RED
end


function demoObject()
    return ShapeRegistry.getDefaultColor()
end


function demoWhen(n)
    local result = "other"
    if n == 1 then
        result = "one"
    elseif n == 2 then
        result = "two"
    elseif n == 3 then
        result = "three"
    elseif n == 4 or n == 5 or n == 6 then
        result = "four-to-six"
    end
    return result
end


function demoWhenV2(n)
    return (function()
if n == 1 then
    return "one"
elseif n == 2 then
    return "two"
elseif n == 3 then
    return "three"
elseif (n >= 4 and n <= 6) then
    return "four-to-six"
else
    return "other"
end
end)()
end


function demoWhenExpression(n)
    return (function()
if n == 1 then
    return "one"
elseif n == 2 then
    return "two"
else
    return "other"
end
end)()
end


function demoWhenNoSubject(x)
    local label = ""
    if x > 100 then
        label = "huge"
    elseif x > 10 then
        label = "big"
    elseif x > 0 then
        label = "positive"
    else
        label = "non-positive"
    end
    return label
end


function demoWhenRange(n)
    local result = "unknown"
    if (n >= 1 and n <= 3) then
        result = "low"
    elseif (n >= 4 and n < 8) then
        result = "mid"
    elseif not (n >= 1 and n <= 10) then
        result = "out"
    else
        result = "high"
    end
    return result
end


