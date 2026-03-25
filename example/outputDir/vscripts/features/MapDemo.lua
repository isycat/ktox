-- package: com.example.features

require("ktox-lib")
ktox_sourcemap_traceback(debug and debug.getinfo and (debug.getinfo(1) or {}).short_src or "", "features/MapDemo.kt", {["1-17"]=1,["18"]=12,["19"]=13,["20"]=14,["21"]=17,["22"]=18,["23"]=21,["24"]=22,["25-27"]=23,["28"]=26,["29"]=27,["30-32"]=30,["33-35"]=31,["36-38"]=34,["39-41"]=35,["42"]=38,["43-45"]=41,["46"]=44,["47-48"]=45,["49-51"]=49,["52-54"]=52,["55-57"]=53,["58-60"]=54,["61"]=57,["62-64"]=58,["65"]=61,["66"]=62,["67"]=63,["68-70"]=66,["71-73"]=67,["74"]=70,["75"]=71,["76"]=74,["77"]=77,["78"]=80,["79"]=81,["80"]=84,["81-85"]=86,["86"]=102,["87"]=105,["88"]=106,["89"]=109,["90"]=110,["91"]=113,["92"]=114,["93-95"]=116}, "com.example.features")

---@class MapDemo
MapDemo = {}
MapDemo.__index = MapDemo

function MapDemo:new()
    local self = setmetatable({}, MapDemo)
    return self
end


---@return number
function demoMaps()
    local scores = {["alice"] = 10, ["bob"] = 20, ["carol"] = 15}
    local empty = {}
    local mutable = {["x"] = 1}
    local hasAlice = ktox_containsKey(scores, "alice")
    local hasScore10 = ktox_containsValue(scores, 10)
    local aliceScore = ktox_getOrDefault(scores, "alice", 0)
    local daveScore = ktox_getOrDefault(scores, "dave", 0)
    local elseScore = ktox_getOrElse(scores, "eve", function()
        return -1
    end)
    local names = ktox_keys(scores)
    local vals = ktox_values(scores)
    local doubled = ktox_mapValues(scores, function(k, v)
        return v * 2
    end)
    local upper = ktox_mapKeys(scores, function(k, v)
        return k .. "_player"
    end)
    local filtered = ktox_filterKeys(scores, function(k)
        return k ~= "bob"
    end)
    local highScores = ktox_filterValues(scores, function(v)
        return v >= 15
    end)
    local copy = ktox_toMap(scores)
    ktox_mapForEach(scores, function(k, v)
        return println(k)
    end)
    for k, v in pairs(scores) do
        println(k)
    end
    local high = ktox_mapFilter(scores, function(k, v)
        return v >= 15
    end)
    local anyBig = ktox_mapAny(scores, function(k, v)
        return v > 15
    end)
    local allPos = ktox_mapAll(scores, function(k, v)
        return v > 0
    end)
    local noneNeg = ktox_mapNone(scores, function(k, v)
        return v < 0
    end)
    local total = ktox_count(scores)
    local bigCount = ktox_mapCount(scores, function(k, v)
        return v >= 15
    end)
    local emptyCheck = ktox_isEmpty(empty)
    local notEmptyCheck = ktox_isNotEmpty(scores)
    local nullOrEmptyCheck = ktox_isNullOrEmpty(empty)
    local putResult = ktox_getOrPut(mutable, "x", function()
        return 99
    end)
    local newPut = ktox_getOrPut(mutable, "y", function()
        return 42
    end)
    local extras = {["dave"] = 5}
    local merged = ktox_plus(scores, extras)
    local withoutBob = ktox_minus(scores, "bob")
    ktox_putAll(mutable, {["z"] = 100})
    local aliceIn = ktox_contains(scores, "alice")
    local daveIn = ktox_contains(scores, "dave")
    local linked = {["one"] = 1, ["two"] = 2}
    return aliceScore + daveScore + elseScore + ((hasAlice and 1 or 0)) + ((hasScore10 and 1 or 0)) + ((anyBig and 1 or 0)) + ((allPos and 1 or 0)) + ((noneNeg and 1 or 0)) + ((emptyCheck and 1 or 0)) + ((notEmptyCheck and 1 or 0)) + ((nullOrEmptyCheck and 1 or 0)) + total + bigCount + putResult + newPut + ((aliceIn and 1 or 0)) + ((not daveIn and 1 or 0))
end

---@return number
function demoMapPlusAssign()
    local m = {["a"] = 1, ["b"] = 2}
    m = ktox_mapPlus(m, {"c", 3})
    local sizeAfterAdd = ktox_count(m)
    m = ktox_minusAssign(m, "b")
    local sizeAfterRemove = ktox_count(m)
    local hasNew = ktox_containsKey(m, "c")
    local hasOld = ktox_containsKey(m, "b")
    return sizeAfterAdd + sizeAfterRemove + ((hasNew and 1 or 0)) + ((not hasOld and 1 or 0))
end

