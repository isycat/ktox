-- package: com.example.features

require("math/Calculator")

NullSafetyDemo = {}
NullSafetyDemo.__index = NullSafetyDemo

function NullSafetyDemo:new()
    local self = setmetatable({}, NullSafetyDemo)
    return self
end


function demoNullSafety()
    local calc = Calculator:new()
    local result
    do
        local __t0 = calc
        local __t1 = (__t0 ~= nil) and __t0:add(3, 7) or nil
        if __t1 ~= nil then
            result = __t1
        else
            result = 0
        end
    end
    return result
end

