-- package: com.example.features

require("ktox-lib")
ktox_sourcemap_traceback(debug and debug.getinfo and (debug.getinfo(1) or {}).short_src or "", "features/OperatorsDemo.kt", {["1-21"]=1,["22"]=13,["23"]=14,["24"]=15,["25"]=16,["26-30"]=17,["31"]=22,["32"]=23,["33"]=24,["34"]=25,["35-39"]=26,["40"]=31,["41"]=32,["42"]=33,["43"]=34,["44-48"]=35,["49"]=40,["50"]=41,["51"]=42,["52"]=43,["53-57"]=44,["58"]=49,["59"]=50,["60"]=51,["61"]=52,["62-66"]=53,["67"]=58,["68"]=59,["69"]=60,["70"]=61,["71-75"]=62,["76"]=68,["77"]=69,["78"]=70,["79"]=71,["80-84"]=72,["85"]=77,["86"]=78,["87-91"]=79,["92"]=84,["93"]=85,["94-95"]=86,["96-100"]=88,["101"]=93,["102"]=94,["103"]=95,["104"]=96,["105-107"]=97,["108-112"]=100,["113"]=105,["114"]=106,["115"]=107,["116-117"]=108,["118-122"]=110,["123"]=115,["124"]=116,["125"]=117,["126"]=118,["127-131"]=119,["132"]=124,["133"]=125,["134"]=126,["135-139"]=127,["140"]=132,["141"]=133,["142"]=134,["143-144"]=135,["145-147"]=137}, "com.example.features")

---@class OperatorsDemo
OperatorsDemo = {}
OperatorsDemo.__index = OperatorsDemo

function OperatorsDemo:new()
    local self = setmetatable({}, OperatorsDemo)
    return self
end

function OperatorsDemo:toString()
    return "com.example.features.OperatorsDemo"
end
OperatorsDemo.__tostring = function(a) return a:toString() end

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

