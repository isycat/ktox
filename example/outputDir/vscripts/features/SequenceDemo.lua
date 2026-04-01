-- package: com.example.features

require("ktox-lib")
ktox_sourcemap_traceback(debug and debug.getinfo and (debug.getinfo(1) or {}).short_src or "", "features/SequenceDemo.kt", {["1-22"]=1,["23"]=19,["24-34"]=20,["35"]=33,["36-38"]=34,["39-41"]=35,["42-44"]=36,["45-49"]=37,["50"]=46,["51-57"]=47,["58-68"]=59,["69-77"]=70,["78-84"]=79,["85-89"]=89}, "com.example.features")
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
    return ktox_asSequence(numbers):filter(function(it)
        return it % 2 == 0
    end):map(function(it)
        return it * 10
    end):take(3):fold(0, function(acc, v)
        return acc + v
    end)
end

---@return number
function demoSequenceShortCircuit()
    local numbers = {1, 2, 3, 4, 5}
    local hasEven = ktox_asSequence(numbers):any(function(it)
        return it % 2 == 0
    end)
    local allPositive = ktox_asSequence(numbers):all(function(it)
        return it > 0
    end)
    local noneNegative = ktox_asSequence(numbers):none(function(it)
        return it < 0
    end)
    return ((hasEven and 1 or 0)) + ((allPositive and 1 or 0)) + ((noneNegative and 1 or 0))
end

---@return number
function demoSequenceDistinctSorted()
    local numbers = {3, 1, 2, 1, 3, 2}
    return ktox_asSequence(numbers):distinct():sorted():fold(0, function(acc, v)
        return acc + v
    end)
end

---@return number
function demoSequenceOf()
    return ktox_asSequence({1, 2, 3, 4, 5}):filter(function(it)
        return it % 2 == 0
    end):map(function(it)
        return it * 2
    end):fold(0, function(acc, v)
        return acc + v
    end)
end

---@return number
function demoGenerateSequence()
    return ktox_generateSequence(1, function(it)
        return (it < 5 and it + 1 or nil)
    end):fold(0, function(acc, v)
        return acc + v
    end)
end

---@return number
function demoSequencePlusElement()
    return ktox_asSequence({1, 2, 3, 4, 5}):plusElement(6):fold(0, function(acc, v)
        return acc + v
    end)
end

---@return number
function demoSequenceMinusElement()
    return ktox_asSequence({1, 2, 3, 4, 5}):minusElement(3):fold(0, function(acc, v)
        return acc + v
    end)
end

