-- package: com.example.features

require("ktox-lib")
ktox_sourcemap_traceback(debug and debug.getinfo and (debug.getinfo(1) or {}).short_src or "", "features/Animal.kt", {["1-50"]=1,["51"]=22,["52"]=23,["53"]=24,["54-56"]=25}, "com.example.features")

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


---@class AnimalDemo
AnimalDemo = {}
AnimalDemo.__index = AnimalDemo

function AnimalDemo:new()
    local self = setmetatable({}, AnimalDemo)
    return self
end


---@return string
function demoInheritance()
    local dog = Dog:new("Rex")
    local desc = dog:describe()
    local sound = dog:bark()
    return tostring(desc) .. ", " .. tostring(sound)
end

