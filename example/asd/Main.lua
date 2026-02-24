-- package: com.example

require("math/Calculator")

local function main()
    local calc = Calculator:new()
    local sum = calc:add(2, 3)
    local product = calc:multiply(4, 5)
    println(sum)
    println(product)
end

main()
