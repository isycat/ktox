-- package: com.example.features

require("ktox-lib")
ktox_sourcemap_traceback(debug and debug.getinfo and (debug.getinfo(1) or {}).short_src or "", {["1"]=1,["2"]=1,["3"]=1,["4"]=1,["5"]=1,["6"]=12,["7"]=12,["8"]=12,["9"]=12,["10"]=12,["11"]=12,["12"]=12,["13"]=12,["14"]=12,["15"]=12,["16"]=12,["17"]=12,["18"]=12,["19"]=12,["20"]=12,["21"]=12,["22"]=12,["23"]=12,["24"]=12,["25"]=12,["26"]=12,["27"]=12,["28"]=12,["29"]=12,["30"]=12,["31"]=12,["32"]=12,["33"]=12,["34"]=12,["35"]=14,["36"]=15,["37"]=16,["38"]=16,["39"]=16,["40"]=16,["41"]=18,["42"]=18,["43"]=20,["44"]=20,["45"]=20,["46"]=23,["47"]=24,["48"]=25,["49"]=26,["50"]=27,["51"]=27,["52"]=27,["53"]=27,["54"]=29,["55"]=29,["56"]=31,["57"]=33,["58"]=33,["59"]=33,["60"]=36,["61"]=37,["62"]=38,["63"]=39,["64"]=40,["65"]=40,["66"]=40,["67"]=40,["68"]=42,["69"]=42,["70"]=44,["71"]=44,["72"]=44,["73"]=47,["74"]=48,["75"]=49,["76"]=50,["77"]=51,["78"]=51,["79"]=51,["80"]=51,["81"]=53,["82"]=53,["83"]=55,["84"]=55,["85"]=55,["86"]=58,["87"]=59,["88"]=60,["89"]=61,["90"]=62,["91"]=62,["92"]=62,["93"]=62,["94"]=64,["95"]=64,["96"]=66,["97"]=66,["98"]=66,["99"]=69,["100"]=70,["101"]=71,["102"]=72,["103"]=73,["104"]=74,["105"]=74,["106"]=74,["107"]=74,["108"]=76,["109"]=76,["110"]=78,["111"]=78,["112"]=78,["113"]=78,["114"]=80,["115"]=80,["116"]=82,["117"]=82,["118"]=82})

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

