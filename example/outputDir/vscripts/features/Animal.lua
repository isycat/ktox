-- package: com.example.features

require("ktox-lib")
ktox_sourcemap_traceback(debug and debug.getinfo and (debug.getinfo(1) or {}).short_src or "", "features/Animal.kt", {["1-62"]=1,["63"]=26,["64"]=27,["65"]=28,["66-68"]=29}, "com.example.features")

---@class Animal
---@field name string
Animal = {}
Animal.__index = Animal

function Animal:new(name)
    local self = setmetatable({}, Animal)
    self.name = name
    return self
end

---@return string
function Animal:describe()
    return "Animal: " .. tostring(self.name)
end

function Animal:toString()
    return "com.example.features.Animal"
end
Animal.__tostring = function(a) return a:toString() end

---@class Dog : Animal
Dog = setmetatable({}, {__index = Animal})
Dog.__index = Dog

function Dog:new(name)
    local self = Animal:new(name)
    setmetatable(self, Dog)
    return self
end

---@return string
function Dog:bark()
    return tostring(self.name) .. " says: Woof!"
end

function Dog:toString()
    return "com.example.features.Dog"
end
Dog.__tostring = function(a) return a:toString() end

---@class AnimalDemo
AnimalDemo = {}
AnimalDemo.__index = AnimalDemo

function AnimalDemo:new()
    local self = setmetatable({}, AnimalDemo)
    return self
end

function AnimalDemo:toString()
    return "com.example.features.AnimalDemo"
end
AnimalDemo.__tostring = function(a) return a:toString() end

---@return string
function demoInheritance()
    local dog = Dog:new("Rex")
    local desc = dog:describe()
    local sound = dog:bark()
    return tostring(desc) .. ", " .. tostring(sound)
end

