-- package: com.example.features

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

