-- package: com.example.features

require("ktox-lib")
ktox_sourcemap_traceback(debug and debug.getinfo and (debug.getinfo(1) or {}).short_src or "", "features/OperatorsDemo.kt", {["1-17"]=1,["18"]=13,["19"]=14,["20"]=15,["21"]=16,["22-26"]=17,["27"]=22,["28"]=23,["29"]=24,["30"]=25,["31-35"]=26,["36"]=31,["37"]=32,["38"]=33,["39"]=34,["40-44"]=35,["45"]=40,["46"]=41,["47"]=42,["48"]=43,["49-53"]=44,["54"]=49,["55"]=50,["56"]=51,["57"]=52,["58-62"]=53,["63"]=58,["64"]=59,["65"]=60,["66"]=61,["67-71"]=62,["72"]=68,["73"]=69,["74"]=70,["75"]=71,["76-80"]=72,["81"]=77,["82"]=78,["83-87"]=79,["88"]=84,["89"]=85,["90-91"]=86,["92-96"]=88,["97"]=93,["98"]=94,["99"]=95,["100"]=96,["101-103"]=97,["104-108"]=100,["109"]=105,["110"]=106,["111"]=107,["112-113"]=108,["114-118"]=110,["119"]=115,["120"]=116,["121"]=117,["122"]=118,["123-127"]=119,["128"]=124,["129"]=125,["130"]=126,["131-135"]=127,["136"]=132,["137"]=133,["138"]=134,["139-140"]=135,["141-143"]=137}, "com.example.features")

---@class OperatorsDemo
OperatorsDemo = {}
OperatorsDemo.__index = OperatorsDemo

function OperatorsDemo:new()
    local self = setmetatable({}, OperatorsDemo)
    return self
end


---@return number
function demoCompoundAssignment()
    local x = 10
    x = ktox_plusAssign(x, 5)
    x = ktox_minusAssign(x, 3)
    x = x * 2
    return x
end

---@return number
function demoDivMod()
    local a = 20
    a = a / 4
    local b = 17
    b = b % 5
    return a + b
end

---@return number
function demoPostIncDec()
    local a = 5
    a = a + 1
    a = a + 1
    a = a - 1
    return a
end

---@return number
function demoPreIncDec()
    local b = 0
    b = b + 1
    b = b + 1
    b = b - 1
    return b
end

---@return number
function demoUnary()
    local pos = 7
    local neg = -pos
    local t = true
    local f = not t
    return (not f and neg + 10 or 0)
end

---@return number
function demoBooleans()
    local tt = true and true
    local tf = true and false
    local ft = false or true
    local ff = false or false
    return ((tt and 1 or 0)) + ((tf and 0 or 1)) + ((ft and 1 or 0)) + ((ff and 0 or 1))
end

---@return number
function demoInequality()
    local x = 5
    local y = 3
    local ne = x ~= y
    local eq = x ~= x
    return ((ne and 1 or 0)) + ((eq and 0 or 1))
end

---@return number
function demoModulo()
    local a = 17 % 5
    local b = 10 % 3
    return a + b
end

---@return number
function demoDoWhile()
    local n = 0
    repeat
        n = n + 1
    until not (n < 5)
    return n
end

---@return number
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

---@return number
function demoForList()
    local items = {10, 20, 30, 40}
    local total = 0
    for _, item in ipairs(items) do
        total = ktox_plusAssign(total, item)
    end
    return total
end

---@return number
function demoElvisStandalone()
    local a = nil
    local b = 42
    local ra = ktox_elvis(a, -1)
    local rb = ktox_elvis(b, -1)
    return ra + rb
end

---@return number
function demoInRangeExpression()
    local x = 5
    local inRange = (x >= 1 and x <= 10)
    local notIn = not (x >= 1 and x <= 4)
    return ((inRange and 1 or 0)) + ((notIn and 1 or 0))
end

---@return number
function demoDestructuringFor()
    local scores = {["a"] = 10, ["b"] = 20, ["c"] = 30}
    local total = 0
    for k, v in pairs(scores) do
        total = ktox_plusAssign(total, v)
    end
    return total
end

