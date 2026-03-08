#pragma once

#include "ktox-lib.hpp"

#include "features/ScopeFunctionsDemo.hpp"
#include "features/CollectionOperationsDemo.hpp"
#include "features/ClassFeaturesDemo.hpp"
#include "features/StringOperationsDemo.hpp"
#include "features/ControlFlowDemo.hpp"
#include "features/Shapes.hpp"
#include "features/InfixAndPropertiesDemo.hpp"
#include "features/Animal.hpp"
#include "features/NullSafetyDemo.hpp"
#include "math/Calculator.hpp"

// package: com.example

namespace com {
    namespace example {

        using namespace features;
        using namespace ktox;
        using namespace math;

        auto main() {
            auto calc = Calculator();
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
            println(demoWhenBlock(1));
            println(demoWhenBlock(3));
            println(demoWhenBlockStatement(0));
            println(demoWhenBlockStatement(5));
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
            println(demoLetTransform());
            println(demoLetChain());
            println(demoAlso());
            println(demoApply());
            println(demoRun());
            println(demoTakeIf());
            println(demoRepeat());
            println(demoStringLength());
            println(demoCaseConversion());
            println(demoStringTrim());
            println(demoStringChecks());
            println(demoStringReplace());
            println(demoStringSplit());
            println(demoStringParsing());
            println(demoForEach());
            println(demoMap());
            println(demoFilter());
            println(demoAnyAll());
            println(demoFirstLast());
            println(demoIsEmpty());
            println(demoSortedReversed());
            println(demoJoinToString());
            println(demoCollectionSize());
            println(demoInfix());
            println(demoPropertyGetters());
            println(demoPropertySetter());
            println(demoImplicitReturn());
            println(demoImplicitReturnLambda());
        }

    } // namespace example
} // namespace com
