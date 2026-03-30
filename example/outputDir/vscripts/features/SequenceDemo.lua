-- package: com.example.features

require("ktox-lib")
ktox_sourcemap_traceback(debug and debug.getinfo and (debug.getinfo(1) or {}).short_src or "", "features/SequenceDemo.kt", {["1-22"]=1,["23"]=19,["24-34"]=20,["35"]=33,["36-38"]=34,["39-41"]=35,["42-44"]=36,["45-49"]=37,["50"]=46,["51-55"]=47}, "com.example.features")
ktox_require("ktox_sequence")

---@class SequenceDemo
SequenceDemo = {}
SequenceDemo.__index = SequenceDemo

function SequenceDemo:new()
    local self = setmetatable({}, SequenceDemo)
    return self
end

function SequenceDemo:toString()
    return "com.example.features.SequenceDemo"
end
SequenceDemo.__tostring = function(a) return a:toString() end

---@return number
function demoSequenceFilterMapTake()
    local numbers = {1, 2, 3, 4, 5, 6, 7, 8, 9, 10}
    return ktox_fold(ktox_take(ktox_map(ktox_filter(ktox_asSequence(numbers), function(it)
        return it % 2 == 0
    end), function(it)
        return it * 10
    end), 3), 0, function(acc, v)
        return acc + v
    end)
end

---@return number
function demoSequenceShortCircuit()
    local numbers = {1, 2, 3, 4, 5}
    local hasEven = ktox_any(ktox_asSequence(numbers), function(it)
        return it % 2 == 0
    end)
    local allPositive = ktox_all(ktox_asSequence(numbers), function(it)
        return it > 0
    end)
    local noneNegative = ktox_none(ktox_asSequence(numbers), function(it)
        return it < 0
    end)
    return ((hasEven and 1 or 0)) + ((allPositive and 1 or 0)) + ((noneNegative and 1 or 0))
end

---@return number
function demoSequenceDistinctSorted()
    local numbers = {3, 1, 2, 1, 3, 2}
    return ktox_fold(ktox_sorted(ktox_distinct(ktox_asSequence(numbers))), 0, function(acc, v)
        return acc + v
    end)
end

