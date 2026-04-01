-- package: com.example.features

require("ktox-lib")
ktox_sourcemap_traceback(debug and debug.getinfo and (debug.getinfo(1) or {}).short_src or "", "features/ClassFeaturesDemo.kt", {["1-18"]=1,["19"]=17,["20-23"]=18,["24-155"]=22,["156"]=89,["157"]=90,["158"]=91,["159"]=92,["160-162"]=93}, "com.example.features")

---@class Counter
---@field count number
Counter = {}
Counter.__index = Counter

function Counter:new()
    local self = setmetatable({}, Counter)
    self.count = 0
    return self
end

---@return number
function Counter:increment()
    self.count = self.count + 1
    return self.count
end

function Counter:reset()
    self.count = 0
end

---@return number
function Counter:readCount()
    return self.count
end

function Counter:toString()
    return "com.example.features.Counter"
end
Counter.__tostring = function(a) return a:toString() end

---@class Rectangle
---@field w number
---@field h number
Rectangle = {}
Rectangle.__index = Rectangle

function Rectangle:new(w, h)
    local self = setmetatable({}, Rectangle)
    self.w = w
    self.h = h
    return self
end

function Rectangle:getArea()
    return self.w * self.h
end

function Rectangle:getPerimeter()
    return (self.w + self.h) * 2
end

function Rectangle:toString()
    return "com.example.features.Rectangle"
end
Rectangle.__tostring = function(a) return a:toString() end

---@class Label
---@field text string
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

---@return string
function Label:readText()
    return self.text
end

function Label:toString()
    return "com.example.features.Label"
end
Label.__tostring = function(a) return a:toString() end

---@class Describable
-- Interface: Describable
local Describable = {}
Describable.__index = Describable

function Describable:describe() end
function Describable:shortName() end

---@class Product
---@field name string
---@field price number
Product = {}
Product.__index = Product

function Product:new(name, price)
    local self = setmetatable({}, Product)
    self.name = name
    self.price = price
    return self
end

---@return string
function Product:describe()
    return tostring(self.name) .. ": " .. tostring(self.price)
end

---@return string
function Product:shortName()
    return self.name
end

function Product:toString()
    return "com.example.features.Product"
end
Product.__tostring = function(a) return a:toString() end

---@class ClassFeaturesDemo
ClassFeaturesDemo = {}
ClassFeaturesDemo.__index = ClassFeaturesDemo

function ClassFeaturesDemo:new()
    local self = setmetatable({}, ClassFeaturesDemo)
    return self
end

function ClassFeaturesDemo:toString()
    return "com.example.features.ClassFeaturesDemo"
end
ClassFeaturesDemo.__tostring = function(a) return a:toString() end

---@param x any
---@return string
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

---@return number
function demoCounter()
    local c = Counter:new()
    c:increment()
    c:increment()
    c:increment()
    return c:readCount()
end

