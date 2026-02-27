-- package: com.example.features

require("ktox-lib")
ktox_sourcemap_traceback(debug and debug.getinfo and (debug.getinfo(1) or {}).short_src or "", {["1"]=1,["2"]=1,["3"]=1,["4"]=1,["5"]=1,["6"]=11,["7"]=11,["8"]=11,["9"]=11,["10"]=11,["11"]=11,["12"]=11,["13"]=11,["14"]=11,["15"]=12,["16"]=12,["17"]=12,["18"]=12,["19"]=12,["20"]=15,["21"]=15,["22"]=15,["23"]=15,["24"]=15,["25"]=15,["26"]=15,["27"]=15,["28"]=15,["29"]=16,["30"]=16,["31"]=16,["32"]=16,["33"]=16,["34"]=19,["35"]=19,["36"]=19,["37"]=19,["38"]=19,["39"]=19,["40"]=19,["41"]=19,["42"]=19,["43"]=21,["44"]=22,["45"]=23,["46"]=24,["47"]=25,["48"]=25,["49"]=25})

Animal = {}
Animal.__index = Animal

function Animal:new(name)
    local self = setmetatable({}, Animal)
    self.name = name
    return self
end

function Animal:describe()
    return "Animal: " .. tostring(self.name)
end


Dog = setmetatable({}, {__index = Animal})
Dog.__index = Dog

function Dog:new(name)
    local self = Animal:new(name)
    setmetatable(self, Dog)
    return self
end

function Dog:bark()
    return tostring(self.name) .. " says: Woof!"
end


AnimalDemo = {}
AnimalDemo.__index = AnimalDemo

function AnimalDemo:new()
    local self = setmetatable({}, AnimalDemo)
    return self
end


function demoInheritance()
    local dog = Dog:new("Rex")
    local desc = dog:describe()
    local sound = dog:bark()
    return tostring(desc) .. ", " .. tostring(sound)
end

