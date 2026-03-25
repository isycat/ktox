-- package: com.example.features

require("ktox-lib")
ktox_sourcemap_traceback(debug and debug.getinfo and (debug.getinfo(1) or {}).short_src or "", "features/CollectionDemo.kt", {["1-17"]=1,["18"]=15,["19-21"]=18,["22-24"]=19,["25-27"]=22,["28-30"]=23,["31-33"]=26,["34-36"]=29,["37-39"]=32,["40-42"]=33,["43-45"]=36,["46-48"]=39,["49-51"]=40,["52-54"]=41,["55-57"]=44,["58-60"]=47,["61-63"]=48,["64-66"]=49,["67"]=52,["68"]=53,["69"]=56,["70"]=57,["71"]=60,["72-74"]=61,["75-77"]=62,["78"]=65,["79"]=66,["80"]=69,["81-83"]=72,["84-86"]=73,["87-89"]=76,["90-92"]=79,["93"]=82,["94"]=83,["95"]=86,["96"]=87,["97"]=90,["98"]=93,["99"]=96,["100-102"]=97,["103-107"]=100,["108"]=112,["109"]=115,["110"]=116,["111"]=119,["112"]=120,["113"]=123,["114"]=124,["115-117"]=126}, "com.example.features")

---@class CollectionDemo
CollectionDemo = {}
CollectionDemo.__index = CollectionDemo

function CollectionDemo:new()
    local self = setmetatable({}, CollectionDemo)
    return self
end


---@return number
function demoCollections()
    local numbers = {1, 2, 3, 4, 5}
    ktox_forEach(numbers, function(it)
        return println(it)
    end)
    ktox_forEachIndexed(numbers, function(i, v)
        return println(i)
    end)
    local doubled = ktox_map(numbers, function(it)
        return it * 2
    end)
    local indexed = ktox_mapIndexed(numbers, function(i, v)
        return i + v
    end)
    local evens = ktox_filter(numbers, function(it)
        return it % 2 == 0
    end)
    local flat = ktox_flatMap(numbers, function(it)
        return {it, it}
    end)
    local sum = ktox_fold(numbers, 0, function(acc, v)
        return acc + v
    end)
    local product = ktox_reduce(numbers, function(acc, v)
        return acc * v
    end)
    local sumDoubled = ktox_sumOf(numbers, function(it)
        return it * 2
    end)
    local hasEven = ktox_any(numbers, function(it)
        return it % 2 == 0
    end)
    local allPositive = ktox_all(numbers, function(it)
        return it > 0
    end)
    local noneNegative = ktox_none(numbers, function(it)
        return it < 0
    end)
    local evenCount = ktox_count(numbers, function(it)
        return it % 2 == 0
    end)
    local firstEven = ktox_find(numbers, function(it)
        return it % 2 == 0
    end)
    local firstOrNull = ktox_firstOrNull(numbers, function(it)
        return it > 10
    end)
    local lastEven = ktox_lastOrNull(numbers, function(it)
        return it % 2 == 0
    end)
    local firstEl = ktox_first(numbers)
    local lastEl = ktox_last(numbers)
    local minVal = ktox_minOrNull(numbers)
    local maxVal = ktox_maxOrNull(numbers)
    local words = {"banana", "apple", "cherry"}
    local shortest = ktox_minByOrNull(words, function(it)
        return #(it)
    end)
    local longest = ktox_maxByOrNull(words, function(it)
        return #(it)
    end)
    local dupes = {1, 2, 2, 3, 3, 3}
    local unique = ktox_distinct(dupes)
    local rev = ktox_reversed(numbers)
    local sortedAsc = ktox_sortedBy(words, function(it)
        return #(it)
    end)
    local sortedDesc = ktox_sortedByDescending(words, function(it)
        return #(it)
    end)
    local grouped = ktox_groupBy(numbers, function(it)
        return (it % 2 == 0 and "even" or "odd")
    end)
    local byVal = ktox_associateBy(numbers, function(it)
        return it * 10
    end)
    local firstTwo = ktox_take(numbers, 2)
    local afterTwo = ktox_drop(numbers, 2)
    local has3 = ktox_contains(numbers, 3)
    local has9 = ktox_contains(numbers, 9)
    local copy = ktox_toList(numbers)
    local combined = ktox_plus(firstTwo, afterTwo)
    local joined = ktox_joinToString(numbers, ", ")
    local joinedFn = ktox_joinToString(numbers, "-", function(it)
        return tostring(it * 2)
    end)
    return sum + evenCount + ((hasEven and 1 or 0)) + ((allPositive and 1 or 0)) + ((noneNegative and 1 or 0)) + ((has3 and 1 or 0)) + ((not has9 and 1 or 0))
end

---@return number
function demoCollectionPlusAssign()
    local list = {1, 2, 3, 4, 5}
    list = ktox_plus(list, {6, 7})
    local sizeAfterAdd = #(list)
    list = ktox_minusAssign(list, 2)
    local sizeAfterRemove = #(list)
    local hasFirst = ktox_contains(list, 1)
    local hasRemoved = ktox_contains(list, 2)
    return sizeAfterAdd + sizeAfterRemove + ((hasFirst and 1 or 0)) + ((not hasRemoved and 1 or 0))
end

