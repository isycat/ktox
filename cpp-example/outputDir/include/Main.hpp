#pragma once

#include "ktox-lib.hpp"

#include "features/ClassFeaturesDemo.hpp"
#include "features/ControlFlowDemo.hpp"
#include "features/Shapes.hpp"
#include "features/Animal.hpp"
#include "features/NullSafetyDemo.hpp"
#include "math/Calculator.hpp"

// package: com.example

namespace com {
    namespace example {

        auto main() {
            const auto calc = Calculator();
            println(calc.add(2, 3));
            println(calc.multiply(4, 5));
            println(calc.divide(10.0, 4.0));
            println(calc.isPositive(7));
            println(demoInheritance());
            println(demoEnum());
            println(demoObject());
            println(demoWhen(2));
            println(demoWhenExpression(-5));
            println(demoWhenExpression(7));
            println(demoWhenExpression(42));
            println(demoControlFlow());
            println(demoRanges());
            println(demoDoWhile());
            println(demoStringTemplate());
            println(demoCounter());
            println(demoProduct());
            println(demoBox());
            println(demoCompanion());
            println(demoNullable());
            println(demoNullableString());
            println(demoNullChain());
        }

    } // namespace example
} // namespace com
