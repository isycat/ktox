-- package: com.example.features

require("ktox-lib")
ktox_sourcemap_traceback(debug and debug.getinfo and (debug.getinfo(1) or {}).short_src or "", "features/NullSafetyDemo.kt", {["1-22"]=1,["23"]=20,["24-26"]=21,["27-37"]=23,["38"]=24,["39"]=25,["40"]=26,["41-45"]=27,["46"]=33,["47-54"]=34,["55-62"]=37,["63-70"]=40,["71-78"]=43,["79-86"]=44,["87"]=47,["88-95"]=48,["96-98"]=50}, "com.example.features")
ktox_require("math/Calculator")

---@class NullSafetyDemo
NullSafetyDemo = {}
NullSafetyDemo.__index = NullSafetyDemo

function NullSafetyDemo:new()
    local self = setmetatable({}, NullSafetyDemo)
    return self
end

function NullSafetyDemo:toString()
    return "com.example.features.NullSafetyDemo"
end
NullSafetyDemo.__tostring = function(a) return a:toString() end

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

