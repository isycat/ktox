-- package: com.example.features

require("ktox-lib")
ktox_sourcemap_traceback(debug and debug.getinfo and (debug.getinfo(1) or {}).short_src or "", "features/Shapes.kt", {["1-43"]=1,["44"]=28,["45"]=29,["46-47"]=30,["48-49"]=31,["50-51"]=32,["52-53"]=33,["54-91"]=35,["92"]=57,["93"]=58,["94-95"]=59,["96-97"]=60,["98-99"]=61,["100-101"]=62,["102-107"]=64,["108"]=69,["109"]=70,["110-111"]=71,["112-113"]=72,["114-115"]=73,["116-117"]=74,["118-120"]=76}, "com.example.features")

---@alias Color "RED" | "GREEN" | "BLUE"
local Color = {}

Color.RED = "RED"
Color.GREEN = "GREEN"
Color.BLUE = "BLUE"

ShapeRegistry = {}

---@return string
function ShapeRegistry.getDefaultColor()
    return "RED"
end


---@class Shapes
Shapes = {}
Shapes.__index = Shapes

function Shapes:new()
    local self = setmetatable({}, Shapes)
    return self
end


---@return Color
function demoEnum()
    return Color.RED
end

---@return string
function demoObject()
    return ShapeRegistry.getDefaultColor()
end

---@param n number
---@return string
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

---@param n number
---@return string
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

---@param n number
---@return string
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

---@param x number
---@return string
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

---@param n number
---@return string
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

