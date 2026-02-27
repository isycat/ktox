-- package: com.example.features

require("ktox-lib")
ktox_sourcemap_traceback(debug and debug.getinfo and (debug.getinfo(1) or {}).short_src or "", "features/InfixAndOperatorDemo.kt", {["1-5"]=1,["6-23"]=13,["24-27"]=15,["28-31"]=18,["32-35"]=21,["36-39"]=24,["40-43"]=27,["44-47"]=30,["48-51"]=33,["52-55"]=36,["56-60"]=39,["61-70"]=46,["71-75"]=47,["76-84"]=50,["85-89"]=51,["90-93"]=56,["94-97"]=59,["98-101"]=68,["102-105"]=75,["106-109"]=81,["110"]=90,["111"]=91,["112"]=92,["113"]=93,["114"]=94,["115"]=95,["116"]=96,["117"]=99,["118"]=100,["119-121"]=102,["122"]=110,["123"]=111,["124-126"]=112,["127"]=118,["128"]=119,["129-131"]=120,["132"]=126,["133"]=127,["134"]=128,["135"]=129,["136-138"]=130,["139"]=137,["140"]=138,["141-145"]=139,["146"]=147,["147"]=148,["148-150"]=149,["151"]=157,["152"]=159,["153"]=161,["154"]=163,["155"]=165,["156-158"]=166,["159"]=174,["160"]=175,["161"]=176,["162"]=177,["163"]=178,["164"]=179,["165-167"]=180,["168"]=189,["169"]=190,["170"]=191,["171"]=192,["172"]=194,["173"]=195,["174"]=196,["175-177"]=198,["178"]=202,["179"]=203,["180-182"]=204})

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

function Vec2:plus(other)
    return Vec2:new(self.x + other.x, self.y + other.y)
end

function Vec2:minus(other)
    return Vec2:new(self.x - other.x, self.y - other.y)
end

function Vec2:times(scalar)
    return Vec2:new(self.x * scalar, self.y * scalar)
end

function Vec2:unaryMinus()
    return Vec2:new(-self.x, -self.y)
end

function Vec2:equals(other)
    return -- is Vec2 check on other and self.x == other.x and self.y == other.y
end

function Vec2:hashCode()
    return 31 * self.x + self.y
end

function Vec2:mag2()
    return self.x * self.x + self.y * self.y
end

function Vec2:compareTo(other)
    return self:mag2() - other:mag2()
end

function Vec2:toString()
    return "(" .. tostring(self.x) .. ", " .. tostring(self.y) .. ")"
end


Multiplier = {}
Multiplier.__index = Multiplier
Multiplier.__call = function(a, ...) return a:invoke(...) end

function Multiplier:new(factor)
    local self = setmetatable({}, Multiplier)
    self.factor = factor
    return self
end

function Multiplier:invoke(x)
    return self.factor * x
end


CoolCat = {}
CoolCat.__index = CoolCat

function CoolCat:new(name)
    local self = setmetatable({}, CoolCat)
    self.name = name
    return self
end

function CoolCat:sayHello()
    return println("Hello, I'm " .. tostring(name) .. "!")
end


function printName(self)
    return println(self.name)
end

function shout(self)
    return self .. " !"
end

function wordCount(self)
    return #ktox_split(self, " ")
end

function lastChar(self)
    return ktox_substring(self, #self - 1)
end

function isBetween(self, range)
    return self > range[1] and self < range[2]
end

function demoVec2Operators()
    local a = Vec2:new(3, 4)
    local b = Vec2:new(1, 2)
    local c = a + b
    local d = a - b
    local e = b * 3
    local neg = -b
    local aGreater = a:compareTo(b) > 0
    local bSmaller = b:compareTo(a) < 0
    return c.x + d.x + e.x + neg.x + ((aGreater and 1 or 0)) + ((bSmaller and 1 or 0))
end

function demoInvokeOperator()
    local triple = Multiplier:new(3)
    return triple:invoke(7)
end

function demoExtensionFunction()
    local word = "hello"
    return shout(word)
end

function demoCustomInfix()
    local x = 5
    local inRange = isBetween(x, {0, 10})
    local notIn = isBetween(x, {5, 10})
    return ((inRange and 1 or 0)) + ((notIn and 1 or 0))
end

function demoWith()
    local v = Vec2:new(10, 20)
    return (function(self)
        return self.x + self.y
    end)(v)
end

function demoToMethod()
    local pair = {"key", 42}
    return {pair}
end

function demoCollectionOperators()
    local combined = ktox_plus({1, 2, 3}, {4, 5})
    local removed = ktox_minus({1, 2, 3, 4, 5}, 3)
    local m = ktox_mapPlus({["x"] = 1}, ({"y", 2}))
    local hasBoth = ktox_containsKey(m, "x") and ktox_containsKey(m, "y")
    return #combined + #removed + ((hasBoth and 1 or 0))
end

function demoMatches()
    local s = "hello123"
    local pattern = "[a-z]+[0-9]+"
    local dotForm = ktox_matches(s, pattern)
    local infixForm = ktox_matches(s, "[a-z]+[0-9]+")
    local noMatch = ktox_matches(s, "[0-9]+")
    return ((dotForm and 1 or 0)) + ((infixForm and 1 or 0)) + ((noMatch and 0 or 1))
end

function demoExtensionProperty()
    local phrase = "hello world foo"
    local wc = wordCount(phrase)
    local lc = lastChar(phrase)
    local single = "one"
    local wc2 = wordCount(single)
    local lc2 = lastChar(single)
    return wc + ((lc == "o" and 1 or 0)) + wc2 + ((lc2 == "e" and 1 or 0))
end

function demoExtensionFunctionOnUserDefined()
    local awesomeCat = CoolCat:new("teacup")
    printName(awesomeCat)
end

