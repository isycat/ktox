-- package: com.example.features

require("ktox-lib")
ktox_sourcemap_traceback(debug and debug.getinfo and (debug.getinfo(1) or {}).short_src or "", {["1"]=1,["2"]=1,["3"]=1,["4"]=1,["5"]=1,["6"]=13,["7"]=13,["8"]=13,["9"]=13,["10"]=13,["11"]=13,["12"]=13,["13"]=13,["14"]=13,["15"]=13,["16"]=13,["17"]=13,["18"]=13,["19"]=13,["20"]=13,["21"]=13,["22"]=13,["23"]=13,["24"]=15,["25"]=15,["26"]=15,["27"]=15,["28"]=18,["29"]=18,["30"]=18,["31"]=18,["32"]=21,["33"]=21,["34"]=21,["35"]=21,["36"]=24,["37"]=24,["38"]=24,["39"]=24,["40"]=27,["41"]=27,["42"]=27,["43"]=27,["44"]=30,["45"]=30,["46"]=30,["47"]=30,["48"]=33,["49"]=33,["50"]=33,["51"]=33,["52"]=36,["53"]=36,["54"]=36,["55"]=36,["56"]=39,["57"]=39,["58"]=39,["59"]=39,["60"]=39,["61"]=46,["62"]=46,["63"]=46,["64"]=46,["65"]=46,["66"]=46,["67"]=46,["68"]=46,["69"]=46,["70"]=46,["71"]=47,["72"]=47,["73"]=47,["74"]=47,["75"]=47,["76"]=53,["77"]=53,["78"]=53,["79"]=53,["80"]=58,["81"]=58,["82"]=58,["83"]=58,["84"]=67,["85"]=68,["86"]=69,["87"]=70,["88"]=71,["89"]=72,["90"]=73,["91"]=76,["92"]=77,["93"]=79,["94"]=79,["95"]=79,["96"]=87,["97"]=88,["98"]=89,["99"]=89,["100"]=89,["101"]=95,["102"]=96,["103"]=97,["104"]=97,["105"]=97,["106"]=103,["107"]=104,["108"]=105,["109"]=106,["110"]=107,["111"]=107,["112"]=107,["113"]=114,["114"]=115,["115"]=116,["116"]=116,["117"]=116,["118"]=116,["119"]=116,["120"]=124,["121"]=125,["122"]=126,["123"]=126,["124"]=126,["125"]=134,["126"]=136,["127"]=138,["128"]=140,["129"]=142,["130"]=143,["131"]=143,["132"]=143,["133"]=151,["134"]=152,["135"]=153,["136"]=154,["137"]=155,["138"]=156,["139"]=157,["140"]=157,["141"]=157})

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


function shout(self)
    return self .. " !"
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

