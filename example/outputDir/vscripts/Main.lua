-- package: com.example

require("math/Calculator")
require("features/CollectionDemo")
require("features/ControlFlowDemo")
require("features/Shapes")
require("features/Animal")
require("features/NullSafetyDemo")

local function main()
    local calc = Calculator:new()
    println(calc:add(2, 3))
    println(calc:multiply(4, 5))
    println(demoInheritance())
    println(demoEnum())
    println(demoObject())
    println(demoWhen(2))
    println(demoWhenV2(5))
    println(demoControlFlow())
    println(demoStringTemplate())
    println(demoNullSafety())
    println(demoScopeFunctions())
    println(demoCollections())
end

main()
