-- package: com.example.features

require("ktox-lib")
ktox_sourcemap_traceback(debug and debug.getinfo and (debug.getinfo(1) or {}).short_src or "", "features/StringDemo.kt", {["1-5"]=1,["6"]=16,["7"]=17,["8-11"]=24,["12"]=27,["13"]=28,["14-17"]=32,["18"]=35,["19"]=36,["20"]=37,["21"]=38,["22-25"]=39,["26"]=42,["27"]=43,["28-31"]=44,["32"]=47,["33"]=48,["34"]=49,["35"]=50,["36"]=51,["37"]=52,["38-41"]=53,["42"]=56,["43"]=57,["44-47"]=58,["48"]=61,["49"]=62,["50"]=63,["51-54"]=64,["55"]=67,["56"]=68,["57-60"]=69,["61"]=72,["62"]=73,["63-66"]=74,["67"]=77,["68"]=78,["69-72"]=79,["73"]=82,["74-77"]=83,["78"]=86,["79"]=87,["80"]=88,["81"]=89,["82-85"]=90,["86"]=93,["87"]=94,["88"]=95,["89"]=96,["90-93"]=97,["94"]=100,["95"]=101,["96"]=102,["97"]=103,["98"]=104,["99-102"]=105,["103"]=108,["104"]=109,["105"]=110,["106-109"]=111,["110"]=114,["111-114"]=115,["115"]=118,["116-119"]=119,["120"]=122,["121"]=123,["122"]=124,["123"]=125,["124-127"]=126})

function demoMultiLineString()
    local poem = ktox_trimIndent("\n        Roses are red,\n        Violets are blue,\n        Kotlin is cool,\n        And Lua is too!\n    ")
    return ktox_first(ktox_lines(poem))
end


function demoTrimMargin()
    local text = ktox_trimMargin("\n        |Hello,\n        |World!\n    ")
    return text
end


function demoStringCase()
    local original = "Hello World"
    local upper = ktox_uppercase(original)
    local lower = ktox_lowercase(original)
    return tostring(upper) .. "/" .. tostring(lower)
end


function demoStringTrim()
    local s = "  hello  "
    return ktox_trim(s)
end


function demoStringSearch()
    local s = "Hello, Kotlin!"
    local idx = ktox_indexOf(s, "Kotlin")
    local starts = ktox_startsWith(s, "Hello")
    local ends = ktox_endsWith(s, "!")
    local contains = ktox_contains(s, "Kotlin")
    return tostring(idx) .. "/" .. tostring(starts) .. "/" .. tostring(ends) .. "/" .. tostring(contains)
end


function demoStringSubstring()
    local s = "Hello, World!"
    return ktox_substring(s, 7, 12)
end


function demoStringSplit()
    local csv = "apple,banana,cherry"
    local parts = ktox_split(csv, ",")
    return #parts
end


function demoStringLines()
    local text = "line1" .. "\n" .. "line2" .. "\n" .. "line3"
    return #ktox_lines(text)
end


function demoStringReplace()
    local s = "Hello, World!"
    return ktox_replace(s, "World", "Kotlin")
end


function demoStringReplaceRegex()
    local s = "foo123bar456"
    return ktox_replaceRegex(s, "[0-9]+", "#")
end


function demoStringRepeat()
    return ktox_repeat("ab", 3)
end


function demoStringPad()
    local n = "42"
    local padded = ktox_padStart(n, 5, '0')
    local paddedEnd = ktox_padEnd(n, 5, '-')
    return tostring(padded) .. "/" .. tostring(paddedEnd)
end


function demoStringRemove()
    local s = "prefixHello"
    local withoutPrefix = ktox_removePrefix(s, "prefix")
    local withoutSuffix = ktox_removeSuffix("HelloSuffix", "Suffix")
    return tostring(withoutPrefix) .. "/" .. tostring(withoutSuffix)
end


function demoStringConvert()
    local n = "42"
    local i = ktox_toInt(n)
    local maybeNull = ktox_toIntOrNull("abc")
    local notNull = ktox_toIntOrNull("10")
    return tostring(i) .. "/" .. tostring(maybeNull == nil) .. "/" .. tostring(notNull ~= nil)
end


function demoStringBlank()
    local blank = "   "
    local notBlank = "hello"
    return tostring(ktox_isBlank(blank)) .. "/" .. tostring(ktox_isNotBlank(notBlank))
end


function demoStringFormat()
    return ktox_format("Hello, %s! You are %d years old.", "World", 30)
end


function demoStringReversed()
    return ktox_reversed("Hello")
end


function demoStringContainsAndCount()
    local s = "Hello, World!"
    local hasWorld = ktox_contains(s, "World")
    local length = #s
    return tostring(hasWorld) .. "/" .. tostring(length)
end


