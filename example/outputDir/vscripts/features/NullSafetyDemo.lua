-- package: com.example.features

require("ktox-lib")
require("math/Calculator")

NullSafetyDemo = {}
NullSafetyDemo.__index = NullSafetyDemo

function NullSafetyDemo:new()
    local self = setmetatable({}, NullSafetyDemo)
    return self
end


function demoNullSafety()
    local calc = nil
    if 1 > 0.0 then
        calc = Calculator:new()
    end
    local testMe = function()
        do
            local __t0 = calc
            local __t1 = (__t0 ~= nil) and __t0:add(3, 7) or nil
            if __t1 ~= nil then
                return __t1
            else
                return -1
            end
        end
    end
    local resultA = testMe()
    calc = nil
    local resultB = testMe()
    return resultA * resultB
end

function demoScopeFunctions()
    local base = 5
    local logged = ktox_also(base, function(it)
        return println(it)
    end)
    local doubled = ktox_let(logged, function(it)
        return it * 2
    end)
    local tripled = ktox_let(doubled, function(n)
        return n + doubled
    end)
    local positive = ktox_takeIf(tripled, function(it)
        return it > 0
    end)
    local negative = ktox_takeIf(tripled, function(it)
        return it < 0
    end)
    local maybeNull = nil
    local safe
    do
        local __t0 = maybeNull
        local __t1 = (__t0 ~= nil) and ktox_also(__t0, function(it)
            return println(it)
        end) or nil
        safe = __t1
    end
    return ((positive ~= nil and positive or 0)) + ((negative ~= nil and negative or -1)) + ((safe == nil and 0 or 1))
end

