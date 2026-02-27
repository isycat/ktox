-- package: com.example.features

require("ktox-lib")
ktox_sourcemap_traceback(debug and debug.getinfo and (debug.getinfo(1) or {}).short_src or "", {["1"]=1,["2"]=1,["3"]=1,["4"]=1,["5"]=1,["6"]=16,["7"]=17,["8"]=24,["9"]=24,["10"]=24,["11"]=27,["12"]=28,["13"]=32,["14"]=32,["15"]=32,["16"]=35,["17"]=36,["18"]=37,["19"]=38,["20"]=39,["21"]=39,["22"]=39,["23"]=42,["24"]=43,["25"]=44,["26"]=44,["27"]=44,["28"]=47,["29"]=48,["30"]=49,["31"]=50,["32"]=51,["33"]=52,["34"]=53,["35"]=53,["36"]=53,["37"]=56,["38"]=57,["39"]=58,["40"]=58,["41"]=58,["42"]=61,["43"]=62,["44"]=63,["45"]=64,["46"]=64,["47"]=64,["48"]=67,["49"]=68,["50"]=69,["51"]=69,["52"]=69,["53"]=72,["54"]=73,["55"]=74,["56"]=74,["57"]=74,["58"]=77,["59"]=78,["60"]=79,["61"]=79,["62"]=79,["63"]=82,["64"]=83,["65"]=83,["66"]=83,["67"]=86,["68"]=87,["69"]=88,["70"]=89,["71"]=90,["72"]=90,["73"]=90,["74"]=93,["75"]=94,["76"]=95,["77"]=96,["78"]=97,["79"]=97,["80"]=97,["81"]=100,["82"]=101,["83"]=102,["84"]=103,["85"]=104,["86"]=105,["87"]=105,["88"]=105,["89"]=108,["90"]=109,["91"]=110,["92"]=111,["93"]=111,["94"]=111,["95"]=114,["96"]=115,["97"]=115,["98"]=115,["99"]=118,["100"]=119,["101"]=119,["102"]=119,["103"]=122,["104"]=123,["105"]=124,["106"]=125,["107"]=126,["108"]=126,["109"]=126})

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

