-- package: com.example.features

require("ktox-lib")
ktox_sourcemap_traceback(debug and debug.getinfo and (debug.getinfo(1) or {}).short_src or "", "features/ExceptionDemo.kt", {["1-5"]=1,["6-30"]=12,["31"]=14,["32"]=15,["33-36"]=16,["37-38"]=18,["39-42"]=20,["43"]=23,["44"]=24,["45"]=25,["46"]=26,["47-50"]=27,["51-52"]=29,["53"]=31,["54-57"]=33,["58"]=36,["59"]=37,["60"]=38,["61"]=39,["62-65"]=40,["66-67"]=42,["68-71"]=44,["72"]=47,["73"]=48,["74"]=49,["75"]=50,["76-79"]=51,["80-81"]=53,["82-85"]=55,["86"]=58,["87"]=59,["88"]=60,["89"]=61,["90-93"]=62,["94-95"]=64,["96-99"]=66,["100"]=69,["101"]=70,["102"]=71,["103"]=72,["104"]=73,["105-108"]=74,["109-110"]=76,["111-114"]=78,["115-116"]=80,["117-120"]=82})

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


