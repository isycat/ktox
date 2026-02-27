-- package: com.example.features

require("ktox-lib")
ktox_sourcemap_traceback(debug and debug.getinfo and (debug.getinfo(1) or {}).short_src or "", "features/ExceptionDemo.kt", {["1-5"]=1,["6-34"]=12,["35"]=14,["36"]=15,["37-40"]=16,["41-42"]=18,["43-45"]=20,["46"]=23,["47"]=24,["48"]=25,["49"]=26,["50-53"]=27,["54-55"]=29,["56"]=31,["57-59"]=33,["60"]=36,["61"]=37,["62"]=38,["63"]=39,["64-67"]=40,["68-69"]=42,["70-72"]=44,["73"]=47,["74"]=48,["75"]=49,["76"]=50,["77-80"]=51,["81-82"]=53,["83-85"]=55,["86"]=58,["87"]=59,["88"]=60,["89"]=61,["90-93"]=62,["94-95"]=64,["96-98"]=66,["99"]=69,["100"]=70,["101"]=71,["102"]=72,["103"]=73,["104-107"]=74,["108-109"]=76,["110-113"]=78,["114-115"]=80,["116-118"]=82})

AppException = {}
AppException.__index = AppException

function AppException:new(message)
    local self = setmetatable({}, AppException)
    self.message = message
    return self
end

function AppException:equals(other)
    return self.message == other.message
end
AppException.__eq = function(a, b) return a:equals(b) end

function AppException:toString()
    return "AppException(" .. "message=" .. tostring(self.message) .. ")"
end
AppException.__tostring = function(a) return a:toString() end

function AppException:copy(message)
    if message == nil then message = self.message end
    return AppException:new(message)
end

function AppException:component1()
    return self.message
end


function demoThrowAndCatch()
    local __ok, __err = pcall(function()
        error(RuntimeException:new("something went wrong"))
    end)
    if not __ok then
        local e = __err
        return "caught: error"
    end
    return "no error"
end

function demoTryCatchFinally()
    local result = ""
    local __ok, __err = pcall(function()
        result = "try"
        error(RuntimeException:new("fail"))
    end)
    if not __ok then
        local e = __err
        result = result .. "+catch"
    end
    result = result .. "+finally"
    return result
end

function demoTrySuccess()
    local result = "error"
    local __ok, __err = pcall(function()
        local x = 42
        result = "success: " .. tostring(x)
    end)
    if not __ok then
        local e = __err
        result = "error"
    end
    return result
end

function demoTryWithNumericOp()
    local result = 0
    local __ok, __err = pcall(function()
        local s = "123"
        result = ktox_toInt(s)
    end)
    if not __ok then
        local e = __err
        result = -1
    end
    return result
end

function demoTryConversionError()
    local result = -1
    local __ok, __err = pcall(function()
        local s = "notanumber"
        result = ktox_toInt(s)
    end)
    if not __ok then
        local e = __err
        result = -1
    end
    return result
end

function demoNestedTryCatch()
    local log = ""
    local __ok, __err = pcall(function()
        log = log .. "outer-try "
        local __ok, __err = pcall(function()
            error(RuntimeException:new("inner"))
        end)
        if not __ok then
            local e = __err
            log = log .. "inner-catch "
        end
        log = log .. "after-inner "
    end)
    if not __ok then
        local e = __err
        log = log .. "outer-catch "
    end
    return ktox_trim(log)
end

