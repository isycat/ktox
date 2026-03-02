-- package: com.example.features

require("ktox-lib")
ktox_sourcemap_traceback(debug and debug.getinfo and (debug.getinfo(1) or {}).short_src or "", "features/OperatorsDemo.kt", {["1-5"]=1,["6-14"]=9,["15"]=12,["16"]=13,["17"]=14,["18"]=15,["19"]=16,["20-23"]=17,["24"]=21,["25"]=22,["26"]=23,["27"]=24,["28"]=25,["29-32"]=26,["33"]=30,["34"]=31,["35"]=32,["36"]=33,["37"]=34,["38-41"]=35,["42"]=39,["43"]=40,["44"]=41,["45"]=42,["46"]=43,["47-50"]=44,["51"]=48,["52"]=49,["53"]=50,["54"]=51,["55"]=52,["56-59"]=53,["60"]=57,["61"]=58,["62"]=59,["63"]=60,["64"]=61,["65-68"]=62,["69"]=67,["70"]=68,["71"]=69,["72"]=70,["73"]=71,["74-77"]=72,["78"]=76,["79"]=77,["80"]=78,["81-84"]=79,["85"]=83,["86"]=84,["87"]=85,["88-89"]=86,["90-93"]=88,["94"]=92,["95"]=93,["96"]=94,["97"]=95,["98"]=96,["99-101"]=97,["102-105"]=100,["106"]=104,["107"]=105,["108"]=106,["109"]=107,["110-111"]=108,["112-115"]=110,["116"]=114,["117"]=115,["118"]=116,["119"]=117,["120"]=118,["121-124"]=119,["125"]=123,["126"]=124,["127"]=125,["128"]=126,["129-132"]=127,["133"]=131,["134"]=132,["135"]=133,["136"]=134,["137-138"]=135,["139-142"]=137})

OperatorsDemo = {}
OperatorsDemo.__index = OperatorsDemo

function OperatorsDemo:new()
    local self = setmetatable({}, OperatorsDemo)
    return self
end


function demoCompoundAssignment()
    local x = 10
    x = ktox_plusAssign(x, 5)
    x = ktox_minusAssign(x, 3)
    x = x * 2
    return x
end


function demoDivMod()
    local a = 20
    a = a / 4
    local b = 17
    b = b % 5
    return a + b
end


function demoPostIncDec()
    local a = 5
    a = a + 1
    a = a + 1
    a = a - 1
    return a
end


function demoPreIncDec()
    local b = 0
    b = b + 1
    b = b + 1
    b = b - 1
    return b
end


function demoUnary()
    local pos = 7
    local neg = -pos
    local t = true
    local f = not t
    return (not f and neg + 10 or 0)
end


function demoBooleans()
    local tt = true and true
    local tf = true and false
    local ft = false or true
    local ff = false or false
    return ((tt and 1 or 0)) + ((tf and 0 or 1)) + ((ft and 1 or 0)) + ((ff and 0 or 1))
end


function demoInequality()
    local x = 5
    local y = 3
    local ne = x ~= y
    local eq = x ~= x
    return ((ne and 1 or 0)) + ((eq and 0 or 1))
end


function demoModulo()
    local a = 17 % 5
    local b = 10 % 3
    return a + b
end


function demoDoWhile()
    local n = 0
    repeat
        n = n + 1
    until not (n < 5)
    return n
end


function demoBreak()
    local found = 0
    for i = 1, 10 do
        if i == 4 then
            found = i
            break
        end
    end
    return found
end


function demoForList()
    local items = {10, 20, 30, 40}
    local total = 0
    for _, item in ipairs(items) do
        total = ktox_plusAssign(total, item)
    end
    return total
end


function demoElvisStandalone()
    local a = nil
    local b = 42
    local ra = (a ~= nil and a or -1)
    local rb = (b ~= nil and b or -1)
    return ra + rb
end


function demoInRangeExpr()
    local x = 5
    local inRange = (x >= 1 and x <= 10)
    local notIn = not (x >= 1 and x <= 4)
    return ((inRange and 1 or 0)) + ((notIn and 1 or 0))
end


function demoDestructuringFor()
    local scores = {["a"] = 10, ["b"] = 20, ["c"] = 30}
    local total = 0
    for k, v in pairs(scores) do
        total = ktox_plusAssign(total, v)
    end
    return total
end


