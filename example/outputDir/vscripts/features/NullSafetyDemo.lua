-- package: com.example.features

require("ktox-lib")
ktox_sourcemap_traceback(debug and debug.getinfo and (debug.getinfo(1) or {}).short_src or "", "features/NullSafetyDemo.kt", {["1-18"]=1,["19"]=20,["20-22"]=21,["23-33"]=23,["34"]=24,["35"]=25,["36"]=26,["37-41"]=27,["42"]=33,["43-50"]=34,["51-58"]=37,["59-66"]=40,["67-74"]=43,["75-82"]=44,["83"]=47,["84-91"]=48,["92-94"]=50}, "com.example.features")
ktox_require("math/Calculator")

---@class NullSafetyDemo
NullSafetyDemo = {}
NullSafetyDemo.__index = NullSafetyDemo

function NullSafetyDemo:new()
    local self = setmetatable({}, NullSafetyDemo)
    return self
end


---@return number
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

---@return number
function demoScopeFunctions()
    local base = 5
    local logged
    do
        local __t0 = base
        local __t1 = (__t0 ~= nil) and ktox_also(__t0, function(it)
            return println(it)
        end) or nil
        logged = __t1
    end
    local doubled
    do
        local __t0 = logged
        local __t1 = (__t0 ~= nil) and ktox_let(__t0, function(it)
            return it * 2
        end) or nil
        doubled = __t1
    end
    local tripled
    do
        local __t0 = doubled
        local __t1 = (__t0 ~= nil) and ktox_let(__t0, function(n)
            return n + doubled
        end) or nil
        tripled = __t1
    end
    local positive
    do
        local __t0 = tripled
        local __t1 = (__t0 ~= nil) and ktox_takeIf(__t0, function(it)
            return it > 0
        end) or nil
        positive = __t1
    end
    local negative
    do
        local __t0 = tripled
        local __t1 = (__t0 ~= nil) and ktox_takeIf(__t0, function(it)
            return it < 0
        end) or nil
        negative = __t1
    end
    local maybeNull = nil
    local safe
    do
        local __t0 = maybeNull
        local __t1 = (__t0 ~= nil) and ktox_also(__t0, function(it)
            return println(it)
        end) or nil
        safe = __t1
    end
    return (ktox_elvis(positive, 0)) + (ktox_elvis(negative, -1)) + ((safe == nil and 0 or 1))
end

