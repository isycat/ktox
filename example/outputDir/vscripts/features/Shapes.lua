-- package: com.example.features

require("ktox-lib")
ktox_sourcemap_traceback(debug and debug.getinfo and (debug.getinfo(1) or {}).short_src or "", {["1"]=1,["2"]=1,["3"]=1,["4"]=1,["5"]=1,["6"]=14,["7"]=14,["8"]=14,["9"]=14,["10"]=14,["11"]=14,["12"]=16,["13"]=16,["14"]=17,["15"]=17,["16"]=17,["17"]=17,["18"]=17,["19"]=20,["20"]=20,["21"]=20,["22"]=20,["23"]=20,["24"]=20,["25"]=20,["26"]=20,["27"]=20,["28"]=22,["29"]=22,["30"]=22,["31"]=22,["32"]=24,["33"]=24,["34"]=24,["35"]=24,["36"]=27,["37"]=28,["38"]=29,["39"]=30,["40"]=30,["41"]=31,["42"]=31,["43"]=32,["44"]=32,["45"]=33,["46"]=33,["47"]=35,["48"]=35,["49"]=35,["50"]=39,["51"]=39,["52"]=39,["53"]=39,["54"]=39,["55"]=39,["56"]=39,["57"]=39,["58"]=39,["59"]=39,["60"]=39,["61"]=39,["62"]=39,["63"]=39,["64"]=39,["65"]=39,["66"]=48,["67"]=48,["68"]=48,["69"]=48,["70"]=48,["71"]=48,["72"]=48,["73"]=48,["74"]=48,["75"]=48,["76"]=48,["77"]=48,["78"]=56,["79"]=57,["80"]=58,["81"]=59,["82"]=59,["83"]=60,["84"]=60,["85"]=61,["86"]=61,["87"]=62,["88"]=62,["89"]=64,["90"]=64,["91"]=64,["92"]=68,["93"]=69,["94"]=70,["95"]=71,["96"]=71,["97"]=72,["98"]=72,["99"]=73,["100"]=73,["101"]=74,["102"]=74,["103"]=76,["104"]=76,["105"]=76})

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

