-- package: com.example.features

require("ktox-lib")
ktox_sourcemap_traceback(debug and debug.getinfo and (debug.getinfo(1) or {}).short_src or "", "features/ExceptionDemo.kt", {["1-34"]=1,["35-39"]=15,["40-41"]=18,["42-46"]=20,["47"]=24,["48-53"]=25,["54-55"]=29,["56"]=31,["57-61"]=33,["62"]=37,["63-68"]=38,["69-70"]=42,["71-75"]=44,["76"]=48,["77-82"]=49,["83-84"]=53,["85-89"]=55,["90"]=59,["91-96"]=60,["97-98"]=64,["99-103"]=66,["104"]=70,["105-117"]=71,["118-119"]=80,["120-122"]=82}, "com.example.features")

---@class AppException
---@field message string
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

---@return string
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

---@return string
function demoTryCatchFinally()
    local result = ""
    local __ok, __err = pcall(function()
        result = "try"
        error(RuntimeException:new("fail"))
    end)
    if not __ok then
        local e = __err
        result = ktox_plusAssign(result, "+catch")
    end
    result = result .. "+finally"
    return result
end

---@return string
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

---@return number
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

---@return number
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

---@return string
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

