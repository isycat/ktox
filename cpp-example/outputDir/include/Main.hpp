#pragma once

#include "ktox-lib.hpp"

#include "features/ScopeFunctionsDemo.hpp"
#include "features/ClassFeaturesDemo.hpp"
#include "features/ControlFlowDemo.hpp"
#include "features/Shapes.hpp"
#include "features/Animal.hpp"
#include "features/NullSafetyDemo.hpp"
#include "math/Calculator.hpp"

using namespace com::example::features;
using namespace com::example::math;

// package: com.example

namespace com {
    namespace example {

        auto main() {
            auto calc = Calculator();
            ktox::println(calc.add(2, 3));
            ktox::println(calc.multiply(4, 5));
            ktox::println(calc.divide(10.0, 4.0));
            ktox::println(calc.isPositive(7));
            ktox::println(demoInheritance());
            ktox::println(demoEnum());
            ktox::println(demoObject());
            ktox::println(demoWhen(2));
            ktox::println(demoWhenExpression(-5));
            ktox::println(demoWhenExpression(7));
            ktox::println(demoWhenExpression(42));
            ktox::println(demoWhenBlock(-3));
            ktox::println(demoWhenBlock(0));
            ktox::println(demoWhenBlock(5));
            ktox::println(demoControlFlow());
            ktox::println(demoRanges());
            ktox::println(demoDoWhile());
            ktox::println(demoStringTemplate());
            ktox::println(demoCounter());
            ktox::println(demoProduct());
            ktox::println(demoBox());
            ktox::println(demoCompanion());
            ktox::println(demoInfix());
            ktox::println(demoGetProperties());
            ktox::println(demoImplicitReturn());
            ktox::println(demoAlso());
            ktox::println(demoRun());
            ktox::println(demoTakeIf());
            ktox::println(demoNullable());
            ktox::println(demoNullableString());
            ktox::println(demoNullChain());
        }

    } // namespace example
} // namespace com
