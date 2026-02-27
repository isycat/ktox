-- package: com.example.features

require("ktox-lib")
ktox_sourcemap_traceback(debug and debug.getinfo and (debug.getinfo(1) or {}).short_src or "", "features/InfixAndOperatorDemo.kt", {["1-5"]=1,["6-23"]=13,["24-27"]=15,["28-31"]=18,["32-35"]=21,["36-39"]=24,["40-43"]=27,["44-47"]=30,["48-51"]=33,["52-55"]=36,["56-60"]=39,["61-70"]=46,["71-75"]=47,["76-84"]=50,["85-89"]=51,["90-93"]=56,["94-97"]=59,["98-101"]=63,["102-105"]=72,["106-109"]=79,["110-113"]=85,["114"]=94,["115"]=95,["116"]=96,["117"]=97,["118"]=98,["119"]=99,["120"]=100,["121"]=103,["122"]=104,["123-125"]=106,["126"]=114,["127"]=115,["128-130"]=116,["131"]=122,["132"]=123,["133-135"]=124,["136"]=130,["137"]=131,["138"]=132,["139"]=133,["140-142"]=134,["143"]=141,["144"]=142,["145-149"]=143,["150"]=151,["151"]=152,["152-154"]=153,["155"]=161,["156"]=163,["157"]=165,["158"]=167,["159"]=169,["160-162"]=170,["163"]=178,["164"]=179,["165"]=180,["166"]=181,["167"]=182,["168"]=183,["169-171"]=184,["172"]=193,["173"]=194,["174"]=195,["175"]=196,["176"]=198,["177"]=199,["178"]=200,["179-181"]=202,["182"]=206,["183"]=207,["184-186"]=208,["187"]=215,["188"]=216,["189-191"]=217})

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


function CoolCat:printName()
    return println(self.name)
end

function CoolCat:greeting()
    return "Hello, I'm " .. tostring(self.name) .. "!"
end

function string_shout(self)
    return self .. " !"
end

function string_wordCount(self)
    return #ktox_split(self, " ")
end

function string_lastChar(self)
    return ktox_substring(self, #self - 1)
end

function int_isBetween(self, range)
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
    return string_shout(word)
end

function demoCustomInfix()
    local x = 5
    local inRange = int_isBetween(x, {0, 10})
    local notIn = int_isBetween(x, {5, 10})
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

function demoClassExtensionProperty()
    local cat = CoolCat:new("Whiskers")
    return cat:greeting()
end

