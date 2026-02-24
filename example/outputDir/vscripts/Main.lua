-- package: com.example

require("math/Calculator")
require("features/demoControlFlow")
require("features/demoEnum")
require("features/demoInheritance")
require("features/demoNullSafety")
require("features/demoObject")
require("features/demoStringTemplate")
require("features/demoWhen")

local function main()
    local calc = Calculator:new()
    println(calc:add(2, 3))
    println(calc:multiply(4, 5))
    println(demoInheritance())
    println(demoEnum())
    println(demoObject())
    println(demoWhen(2))
    println(demoControlFlow())
    println(demoStringTemplate())
    println(demoNullSafety())
end

main()
