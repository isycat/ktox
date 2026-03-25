-- package: com.example.features

require("ktox-lib")
ktox_sourcemap_traceback(debug and debug.getinfo and (debug.getinfo(1) or {}).short_src or "", "features/StringDemo.kt", {["1-7"]=1,["8"]=17,["9-13"]=24,["14"]=28,["15-19"]=32,["20"]=36,["21"]=37,["22"]=38,["23-27"]=39,["28"]=43,["29-33"]=44,["34"]=48,["35"]=49,["36"]=50,["37"]=51,["38"]=52,["39-43"]=53,["44"]=57,["45-49"]=58,["50"]=62,["51"]=63,["52-56"]=64,["57"]=68,["58-62"]=69,["63"]=73,["64-68"]=74,["69"]=78,["70-74"]=79,["75-79"]=83,["80"]=87,["81"]=88,["82"]=89,["83-87"]=90,["88"]=94,["89"]=95,["90"]=96,["91-95"]=97,["96"]=101,["97"]=102,["98"]=103,["99"]=104,["100-104"]=105,["105"]=109,["106"]=110,["107-111"]=111,["112-116"]=115,["117-121"]=119,["122"]=123,["123"]=124,["124"]=125,["125-127"]=126}, "com.example.features")

---@return string
function demoMultiLineString()
    local poem = ktox_trimIndent("\n        Roses are red,\n        Violets are blue,\n        Kotlin is cool,\n        And Lua is too!\n    ")
    return ktox_first(ktox_lines(poem))
end

---@return string
function demoTrimMargin()
    local text = ktox_trimMargin("\n        |Hello,\n        |World!\n    ")
    return text
end

---@return string
function demoStringCase()
    local original = "Hello World"
    local upper = ktox_uppercase(original)
    local lower = ktox_lowercase(original)
    return tostring(upper) .. "/" .. tostring(lower)
end

---@return string
function demoStringTrim()
    local s = "  hello  "
    return ktox_trim(s)
end

---@return string
function demoStringSearch()
    local s = "Hello, Kotlin!"
    local idx = ktox_indexOf(s, "Kotlin")
    local starts = ktox_startsWith(s, "Hello")
    local ends = ktox_endsWith(s, "!")
    local contains = ktox_contains(s, "Kotlin")
    return tostring(idx) .. "/" .. tostring(starts) .. "/" .. tostring(ends) .. "/" .. tostring(contains)
end

---@return string
function demoStringSubstring()
    local s = "Hello, World!"
    return ktox_substring(s, 7, 12)
end

---@return number
function demoStringSplit()
    local csv = "apple,banana,cherry"
    local parts = ktox_split(csv, ",")
    return #(parts)
end

---@return number
function demoStringLines()
    local text = "line1" .. "\n" .. "line2" .. "\n" .. "line3"
    return #(ktox_lines(text))
end

---@return string
function demoStringReplace()
    local s = "Hello, World!"
    return ktox_replace(s, "World", "Kotlin")
end

---@return string
function demoStringReplaceRegex()
    local s = "foo123bar456"
    return ktox_replaceRegex(s, "\[0-9\]+", "#")
end

---@return string
function demoStringRepeat()
    return ktox_repeat("ab", 3)
end

---@return string
function demoStringPad()
    local n = "42"
    local padded = ktox_padStart(n, 5, '0')
    local paddedEnd = ktox_padEnd(n, 5, '-')
    return tostring(padded) .. "/" .. tostring(paddedEnd)
end

---@return string
function demoStringRemove()
    local s = "prefixHello"
    local withoutPrefix = ktox_removePrefix(s, "prefix")
    local withoutSuffix = ktox_removeSuffix("HelloSuffix", "Suffix")
    return tostring(withoutPrefix) .. "/" .. tostring(withoutSuffix)
end

---@return string
function demoStringConvert()
    local n = "42"
    local i = ktox_toInt(n)
    local maybeNull = ktox_toIntOrNull("abc")
    local notNull = ktox_toIntOrNull("10")
    return tostring(i) .. "/" .. tostring(maybeNull == nil) .. "/" .. tostring(notNull ~= nil)
end

---@return string
function demoStringBlank()
    local blank = "   "
    local notBlank = "hello"
    return tostring(ktox_isBlank(blank)) .. "/" .. tostring(ktox_isNotBlank(notBlank))
end

---@return string
function demoStringFormat()
    return ktox_format("Hello, %s! You are %d years old.", "World", 30)
end

---@return string
function demoStringReversed()
    return ktox_reversed("Hello")
end

---@return string
function demoStringContainsAndCount()
    local s = "Hello, World!"
    local hasWorld = ktox_contains(s, "World")
    local length = #(s)
    return tostring(hasWorld) .. "/" .. tostring(length)
end

