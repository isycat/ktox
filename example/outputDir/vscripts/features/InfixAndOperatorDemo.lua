-- package: com.example.features

require("ktox-lib")
ktox_sourcemap_traceback(debug and debug.getinfo and (debug.getinfo(1) or {}).short_src or "", "features/InfixAndOperatorDemo.kt", {["1-119"]=1,["120-124"]=63,["125-145"]=67,["146-150"]=79,["151-155"]=83,["156-160"]=87,["161-165"]=91,["166-202"]=95,["203"]=139,["204"]=140,["205"]=141,["206"]=142,["207"]=143,["208"]=144,["209"]=147,["210"]=148,["211-215"]=150,["216"]=159,["217-221"]=160,["222"]=167,["223-227"]=168,["228"]=175,["229"]=176,["230"]=177,["231-235"]=178,["236"]=186,["237-243"]=187,["244"]=196,["245-249"]=197,["250"]=207,["251"]=209,["252"]=211,["253"]=213,["254-258"]=214,["259"]=223,["260"]=224,["261"]=225,["262"]=226,["263"]=227,["264-268"]=228,["269"]=238,["270"]=239,["271"]=240,["272"]=242,["273"]=243,["274"]=244,["275-278"]=246,["279"]=251,["280-284"]=252,["285"]=260,["286-290"]=261,["291"]=269,["292"]=270,["293"]=271,["294"]=272,["295-299"]=273,["300"]=281,["301"]=282,["302"]=283,["303"]=284,["304"]=285,["305"]=286,["306-308"]=287}, "com.example.features")

---@class Vec2
---@field x number
---@field y number
Vec2 = {}
Vec2.__index = Vec2
Vec2.__add = function(a, b) return a:plus(b) end
Vec2.__sub = function(a, b) return a:minus(b) end
Vec2.__mul = function(a, b) return a:times(b) end
Vec2.__unm = function(a) return a:unaryMinus() end
Vec2.__eq = function(a, b) return a:equals(b) end
Vec2.__lt = function(a, b) return a:compareTo(b) < 0 end
Vec2.__le = function(a, b) return a:compareTo(b) <= 0 end
Vec2.__tostring = function(a) return a:toString() end

function Vec2:new(x, y)
    local self = setmetatable({}, Vec2)
    self.x = x
    self.y = y
    return self
end

---@param other Vec2
---@return Vec2
function Vec2:plus(other)
    return Vec2:new(self.x + other.x, self.y + other.y)
end

---@param other Vec2
---@return Vec2
function Vec2:minus(other)
    return Vec2:new(self.x - other.x, self.y - other.y)
end

---@param scalar number
---@return Vec2
function Vec2:times(scalar)
    return Vec2:new(self.x * scalar, self.y * scalar)
end

---@return Vec2
function Vec2:unaryMinus()
    return Vec2:new(-self.x, -self.y)
end

---@param other any?
---@return boolean
function Vec2:equals(other)
    return ktox_isinstance(other, Vec2) and self.x == other.x and self.y == other.y
end

---@return number
function Vec2:hashCode()
    return 31 * self.x + self.y
end

---@return number
function Vec2:mag2()
    return self.x * self.x + self.y * self.y
end

---@param other Vec2
---@return number
function Vec2:compareTo(other)
    return self:mag2() - other:mag2()
end

---@return string
function Vec2:toString()
    return "(" .. tostring(self.x) .. ", " .. tostring(self.y) .. ")"
end


---@class Multiplier
---@field factor number
Multiplier = {}
Multiplier.__index = Multiplier
Multiplier.__call = function(a, ...) return a:invoke(...) end

function Multiplier:new(factor)
    local self = setmetatable({}, Multiplier)
    self.factor = factor
    return self
end

---@param x number
---@return number
function Multiplier:invoke(x)
    return self.factor * x
end

function Multiplier:toString()
    return "com.example.features.Multiplier"
end
Multiplier.__tostring = function(a) return a:toString() end

---@class CoolCat
---@field name string
---@field coolPoints number
CoolCat = {}
CoolCat.__index = CoolCat

function CoolCat:new(name)
    local self = setmetatable({}, CoolCat)
    self.name = name
    self.coolPoints = 0
    return self
end

function CoolCat:sayHello()
    return println("Hello, I\'m " .. tostring(name) .. "!")
end

---@param amount number
function CoolCat:plusAssign(amount)
    self.coolPoints = ktox_plusAssign(self.coolPoints, amount)
end

---@param amount number
function CoolCat:minusAssign(amount)
    self.coolPoints = ktox_minusAssign(self.coolPoints, amount)
end

function CoolCat:toString()
    return "com.example.features.CoolCat"
end
CoolCat.__tostring = function(a) return a:toString() end

---@class Accumulator
---@field value number
Accumulator = {}
Accumulator.__index = Accumulator

function Accumulator:new(value)
    local self = setmetatable({}, Accumulator)
    self.value = value
    return self
end

---@param n number
function Accumulator:plusAssign(n)
    self.value = ktox_plusAssign(self.value, n)
end

---@param n number
function Accumulator:minusAssign(n)
    self.value = ktox_minusAssign(self.value, n)
end

---@param n number
function Accumulator:timesAssign(n)
    self.value = self.value * n
end

---@param n number
function Accumulator:divAssign(n)
    self.value = self.value / n
end

---@param n number
function Accumulator:remAssign(n)
    self.value = self.value % n
end

function Accumulator:toString()
    return "com.example.features.Accumulator"
end
Accumulator.__tostring = function(a) return a:toString() end

function CoolCat:printName()
    return println(self.name)
end

function CoolCat:greeting()
    return "Hello, I\'m " .. tostring(self.name) .. "!"
end

---@return string
function string_shout(self)
    return self .. " !"
end

function string_wordCount(self)
    return #(ktox_split(self, " "))
end

function string_lastChar(self)
    return ktox_substring(self, #(self) - 1)
end

---@param range Pair
---@return boolean
function int_isBetween(self, range)
    return self > range[1] and self < range[2]
end

---@return number
function demoVec2Operators()
    local a = Vec2:new(3, 4)
    local b = Vec2:new(1, 2)
    local c = a + b
    local d = a - b
    local e = b * 3
    local neg = b:unaryMinus()
    local aGreater = a:compareTo(b) > 0
    local bSmaller = b:compareTo(a) < 0
    return c.x + d.x + e.x + neg.x + ((aGreater and 1 or 0)) + ((bSmaller and 1 or 0))
end

---@return number
function demoInvokeOperator()
    local triple = Multiplier:new(3)
    return triple:invoke(7)
end

---@return string
function demoExtensionFunction()
    local word = "hello"
    return string_shout(word)
end

---@return number
function demoCustomInfix()
    local x = 5
    local inRange = int_isBetween(x, {0, 10})
    local notIn = int_isBetween(x, {5, 10})
    return ((inRange and 1 or 0)) + ((notIn and 1 or 0))
end

---@return number
function demoWith()
    local v = Vec2:new(10, 20)
    return (function(self)
        return self.x + self.y
    end)(v)
end

---@return table
function demoToMethod()
    local pair = {"key", 42}
    return {pair}
end

---@return number
function demoCollectionOperators()
    local combined = ktox_plus({1, 2, 3}, {4, 5})
    local removed = ktox_minus({1, 2, 3, 4, 5}, 3)
    local m = ktox_mapPlus({["x"] = 1}, ({"y", 2}))
    local hasBoth = ktox_containsKey(m, "x") and ktox_containsKey(m, "y")
    return #(combined) + #(removed) + ((hasBoth and 1 or 0))
end

---@return number
function demoMatches()
    local s = "hello123"
    local pattern = "\[a-z\]+\[0-9\]+"
    local dotForm = ktox_matches(s, pattern)
    local infixForm = ktox_matches(s, "\[a-z\]+\[0-9\]+")
    local noMatch = ktox_matches(s, "\[0-9\]+")
    return ((dotForm and 1 or 0)) + ((infixForm and 1 or 0)) + ((noMatch and 0 or 1))
end

---@return number
function demoExtensionProperty()
    local phrase = "hello world foo"
    local wc = string_wordCount(phrase)
    local lc = string_lastChar(phrase)
    local single = "one"
    local wc2 = string_wordCount(single)
    local lc2 = string_lastChar(single)
    return wc + ((lc == "o" and 1 or 0)) + wc2 + ((lc2 == "e" and 1 or 0))
end

function demoExtensionFunctionOnUserDefined()
    local awesomeCat = CoolCat:new("teacup")
    awesomeCat:printName()
end

---@return string
function demoClassExtensionProperty()
    local cat = CoolCat:new("Whiskers")
    return cat:greeting()
end

---@return number
function demoCoolCatPlusAssign()
    local cat = CoolCat:new("Mittens")
    cat:plusAssign(10)
    cat:plusAssign(5)
    cat:minusAssign(3)
    return cat.coolPoints
end

---@return number
function demoAllCompoundAssignOverloads()
    local acc = Accumulator:new(10)
    acc:plusAssign(5)
    acc:minusAssign(3)
    acc:timesAssign(2)
    acc:divAssign(4)
    acc:remAssign(5)
    return acc.value
end

