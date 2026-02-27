-- package: com.example.features

require("ktox-lib")
ktox_sourcemap_traceback(debug and debug.getinfo and (debug.getinfo(1) or {}).short_src or "", "features/Shapes.kt", {["1-5"]=1,["6-11"]=14,["12-13"]=16,["14-18"]=17,["19-27"]=20,["28-31"]=22,["32-35"]=24,["36"]=27,["37"]=28,["38"]=29,["39-40"]=30,["41-42"]=31,["43-44"]=32,["45-46"]=33,["47-49"]=35,["50-65"]=39,["66-77"]=48,["78"]=56,["79"]=57,["80"]=58,["81-82"]=59,["83-84"]=60,["85-86"]=61,["87-88"]=62,["89-91"]=64,["92"]=68,["93"]=69,["94"]=70,["95-96"]=71,["97-98"]=72,["99-100"]=73,["101-102"]=74,["103-105"]=76})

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

