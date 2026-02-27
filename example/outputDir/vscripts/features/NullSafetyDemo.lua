-- package: com.example.features

require("ktox-lib")
ktox_sourcemap_traceback(debug and debug.getinfo and (debug.getinfo(1) or {}).short_src or "", {["1"]=1,["2"]=1,["3"]=1,["4"]=1,["5"]=1,["6"]=1,["7"]=17,["8"]=17,["9"]=17,["10"]=17,["11"]=17,["12"]=17,["13"]=17,["14"]=17,["15"]=17,["16"]=19,["17"]=20,["18"]=21,["19"]=21,["20"]=21,["21"]=23,["22"]=23,["23"]=23,["24"]=23,["25"]=23,["26"]=23,["27"]=23,["28"]=23,["29"]=23,["30"]=23,["31"]=23,["32"]=24,["33"]=25,["34"]=26,["35"]=27,["36"]=27,["37"]=27,["38"]=31,["39"]=33,["40"]=34,["41"]=34,["42"]=34,["43"]=34,["44"]=34,["45"]=34,["46"]=34,["47"]=34,["48"]=37,["49"]=37,["50"]=37,["51"]=37,["52"]=37,["53"]=37,["54"]=37,["55"]=37,["56"]=40,["57"]=40,["58"]=40,["59"]=40,["60"]=40,["61"]=40,["62"]=40,["63"]=40,["64"]=43,["65"]=43,["66"]=43,["67"]=43,["68"]=43,["69"]=43,["70"]=43,["71"]=43,["72"]=44,["73"]=44,["74"]=44,["75"]=44,["76"]=44,["77"]=44,["78"]=44,["79"]=44,["80"]=47,["81"]=48,["82"]=48,["83"]=48,["84"]=48,["85"]=48,["86"]=48,["87"]=48,["88"]=48,["89"]=50,["90"]=50,["91"]=50})
ktox_require("math/Calculator")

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
    return ((positive ~= nil and positive or 0)) + ((negative ~= nil and negative or -1)) + ((safe == nil and 0 or 1))
end

