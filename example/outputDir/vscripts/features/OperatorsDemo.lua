-- package: com.example.features

require("ktox-lib")
ktox_sourcemap_traceback(debug and debug.getinfo and (debug.getinfo(1) or {}).short_src or "", {["1"]=1,["2"]=1,["3"]=1,["4"]=1,["5"]=1,["6"]=9,["7"]=9,["8"]=9,["9"]=9,["10"]=9,["11"]=9,["12"]=9,["13"]=9,["14"]=9,["15"]=12,["16"]=13,["17"]=14,["18"]=15,["19"]=16,["20"]=17,["21"]=17,["22"]=17,["23"]=21,["24"]=22,["25"]=23,["26"]=24,["27"]=25,["28"]=26,["29"]=26,["30"]=26,["31"]=30,["32"]=31,["33"]=32,["34"]=33,["35"]=34,["36"]=35,["37"]=35,["38"]=35,["39"]=39,["40"]=40,["41"]=41,["42"]=42,["43"]=43,["44"]=44,["45"]=44,["46"]=44,["47"]=48,["48"]=49,["49"]=50,["50"]=51,["51"]=52,["52"]=53,["53"]=53,["54"]=53,["55"]=57,["56"]=58,["57"]=59,["58"]=60,["59"]=61,["60"]=62,["61"]=62,["62"]=62,["63"]=67,["64"]=68,["65"]=69,["66"]=70,["67"]=71,["68"]=72,["69"]=72,["70"]=72,["71"]=76,["72"]=77,["73"]=78,["74"]=79,["75"]=79,["76"]=79,["77"]=83,["78"]=84,["79"]=85,["80"]=86,["81"]=86,["82"]=88,["83"]=88,["84"]=88,["85"]=92,["86"]=93,["87"]=94,["88"]=95,["89"]=96,["90"]=97,["91"]=97,["92"]=97,["93"]=100,["94"]=100,["95"]=100,["96"]=104,["97"]=105,["98"]=106,["99"]=107,["100"]=108,["101"]=108,["102"]=110,["103"]=110,["104"]=110,["105"]=114,["106"]=115,["107"]=116,["108"]=117,["109"]=118,["110"]=119,["111"]=119,["112"]=119,["113"]=123,["114"]=124,["115"]=125,["116"]=126,["117"]=127,["118"]=127,["119"]=127,["120"]=131,["121"]=132,["122"]=133,["123"]=134,["124"]=135,["125"]=135,["126"]=137,["127"]=137,["128"]=137})

OperatorsDemo = {}
OperatorsDemo.__index = OperatorsDemo

function OperatorsDemo:new()
    local self = setmetatable({}, OperatorsDemo)
    return self
end


function demoCompoundAssignment()
    local x = 10
    x = x + 5
    x = x - 3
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
        total = total + item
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
        total = total + v
    end
    return total
end

