-- package: com.example.features

require("ktox-lib")
ktox_sourcemap_traceback(debug and debug.getinfo and (debug.getinfo(1) or {}).short_src or "", {["1"]=1,["2"]=1,["3"]=1,["4"]=1,["5"]=1,["6"]=13,["7"]=13,["8"]=13,["9"]=13,["10"]=13,["11"]=13,["12"]=13,["13"]=13,["14"]=13,["15"]=16,["16"]=17,["17"]=18,["18"]=18,["19"]=18,["20"]=21,["21"]=22,["22"]=22,["23"]=22,["24"]=25,["25"]=25,["26"]=25,["27"]=25,["28"]=25,["29"]=29,["30"]=29,["31"]=29,["32"]=29,["33"]=29,["34"]=29,["35"]=29,["36"]=29,["37"]=29,["38"]=29,["39"]=29,["40"]=29,["41"]=30,["42"]=30,["43"]=30,["44"]=30,["45"]=33,["46"]=33,["47"]=33,["48"]=33,["49"]=33,["50"]=38,["51"]=38,["52"]=38,["53"]=38,["54"]=38,["55"]=38,["56"]=38,["57"]=38,["58"]=38,["59"]=39,["60"]=40,["61"]=40,["62"]=40,["63"]=42,["64"]=42,["65"]=42,["66"]=42,["67"]=42,["68"]=49,["69"]=49,["70"]=49,["71"]=49,["72"]=49,["73"]=49,["74"]=49,["75"]=59,["76"]=59,["77"]=59,["78"]=59,["79"]=59,["80"]=59,["81"]=59,["82"]=59,["83"]=59,["84"]=59,["85"]=60,["86"]=60,["87"]=60,["88"]=60,["89"]=61,["90"]=61,["91"]=61,["92"]=61,["93"]=61,["94"]=64,["95"]=64,["96"]=64,["97"]=64,["98"]=64,["99"]=64,["100"]=64,["101"]=64,["102"]=64,["103"]=67,["104"]=67,["105"]=67,["106"]=67,["107"]=67,["108"]=67,["109"]=67,["110"]=67,["111"]=67,["112"]=67,["113"]=67,["114"]=67,["115"]=67,["116"]=67,["117"]=75,["118"]=76,["119"]=77,["120"]=78,["121"]=79,["122"]=80,["123"]=80,["124"]=80})

Counter = {}
Counter.__index = Counter

function Counter:new()
    local self = setmetatable({}, Counter)
    self.count = 0
    return self
end

function Counter:increment()
    self.count = self.count + 1
    return self.count
end

function Counter:reset()
    self.count = 0
end

function Counter:readCount()
    return self.count
end


Rectangle = {}
Rectangle.__index = Rectangle

function Rectangle:new(w, h)
    local self = setmetatable({}, Rectangle)
    self.w = w
    self.h = h
    self.area = nil
    self.perimeter = nil
    return self
end

function Rectangle:getArea()
    return self.w * self.h
end

function Rectangle:getPerimeter()
    return (self.w + self.h) * 2
end


Label = {}
Label.__index = Label

function Label:new(initial)
    local self = setmetatable({}, Label)
    self.text = initial
    return self
end

function Label:setText(v)
    self.text = v
end

function Label:readText()
    return self.text
end


-- Interface: Describable
local Describable = {}
Describable.__index = Describable

function Describable:describe() end
function Describable:shortName() end

Product = {}
Product.__index = Product

function Product:new(name, price)
    local self = setmetatable({}, Product)
    self.name = name
    self.price = price
    return self
end

function Product:describe()
    return tostring(self.name) .. ": " .. tostring(self.price)
end

function Product:shortName()
    return self.name
end


ClassFeaturesDemo = {}
ClassFeaturesDemo.__index = ClassFeaturesDemo

function ClassFeaturesDemo:new()
    local self = setmetatable({}, ClassFeaturesDemo)
    return self
end


function demoTypeWhen(x)
    return (function()
if type(x) == "string" then
    return "string"
elseif type(x) == "number" then
    return "number"
elseif type(x) == "boolean" then
    return "boolean"
else
    return "other"
end
end)()
end

function demoCounter()
    local c = Counter:new()
    c:increment()
    c:increment()
    c:increment()
    return c:readCount()
end

