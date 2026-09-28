#pragma once

#include "ktox-lib.hpp"

#include "features/ScopeFunctionsDemo.hpp"
#include "features/CollectionOperationsDemo.hpp"
#include "features/AdvancedCollectionsDemo.hpp"
#include "features/ClassFeaturesDemo.hpp"
#include "features/MapOperationsDemo.hpp"
#include "features/NewFeaturesDemo.hpp"
#include "features/StringOperationsDemo.hpp"
#include "features/ExceptionHandlingDemo.hpp"
#include "features/AdditionalStringAndMiscDemo.hpp"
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
            auto calc = std::make_shared<Calculator>();
            ktox::println(calc->add(2, 3));
            ktox::println(calc->multiply(4, 5));
            ktox::println(calc->divide(10.0, 4.0));
            ktox::println(calc->isPositive(7));
            ktox::println(demoInheritance());
            ktox::println(demoEnum());
            ktox::println(demoObject());
            ktox::println(demoWhen(2));
            ktox::println(demoWhenExpression(-5));
            ktox::println(demoWhenExpression(7));
            ktox::println(demoWhenExpression(42));
            ktox::println(demoWhenBlock(1));
            ktox::println(demoWhenBlock(3));
            ktox::println(demoWhenBlockStatement(0));
            ktox::println(demoWhenBlockStatement(5));
            ktox::println(demoControlFlow());
            ktox::println(demoRanges());
            ktox::println(demoDoWhile());
            ktox::println(demoStringTemplate());
            ktox::println(demoCounter());
            ktox::println(demoProduct());
            ktox::println(demoBox());
            ktox::println(demoCompanion());
            ktox::println(demoNullable());
            ktox::println(demoNullableString());
            ktox::println(demoNullChain());
            ktox::println(demoLetTransform());
            ktox::println(demoLetChain());
            ktox::println(demoAlso());
            ktox::println(demoApply());
            ktox::println(demoRun());
            ktox::println(demoTakeIf());
            ktox::println(demoRepeat());
            ktox::println(demoStringLength());
            ktox::println(demoCaseConversion());
            ktox::println(demoStringTrim());
            ktox::println(demoStringChecks());
            ktox::println(demoStringReplace());
            ktox::println(demoStringSplit());
            ktox::println(demoStringParsing());
            ktox::println(demoForEach());
            ktox::println(demoMap());
            ktox::println(demoFilter());
            ktox::println(demoAnyAll());
            ktox::println(demoFirstLast());
            ktox::println(demoIsEmpty());
            ktox::println(demoSortedReversed());
            ktox::println(demoJoinToString());
            ktox::println(demoCollectionSize());
            ktox::println(demoInfix());
            ktox::println(demoPropertyGetters());
            ktox::println(demoPropertySetter());
            ktox::println(demoImplicitReturn());
            ktox::println(demoImplicitReturnLambda());
            ktox::println(demoFlatMap());
            ktox::println(demoZip());
            ktox::println(demoTakeDrop());
            ktox::println(demoTakeDropWhile());
            ktox::println(demoDistinct());
            ktox::println(demoSum());
            ktox::println(demoSumOf());
            ktox::println(demoFold());
            ktox::println(demoReduce());
            ktox::println(demoForEachIndexed());
            ktox::println(demoMapIndexed());
            ktox::println(demoFilterIndexed());
            ktox::println(demoGroupBy());
            ktox::println(demoAssociateBy());
            ktox::println(demoSortedBy());
            ktox::println(demoSortedByDescending());
            ktox::println(demoMinMaxByOrNull());
            ktox::println(demoFlatten());
            ktox::println(demoConcat());
            ktox::println(demoBuildMap());
            ktox::println(demoMapLiteral());
            ktox::println(demoMapAccess());
            ktox::println(demoContainsKey());
            ktox::println(demoGetOrDefault());
            ktox::println(demoMapIsEmpty());
            ktox::println(demoMapSize());
            ktox::println(demoMapKeys());
            ktox::println(demoMapValues());
            ktox::println(demoMapValuesTransform());
            ktox::println(demoFilterKeys());
            ktox::println(demoFilterValues());
            ktox::println(demoForEachMap());
            ktox::println(demoPairsToMap());
            ktox::println(demoThrowAndCatch());
            ktox::println(demoCatchWithMessage());
            ktox::println(demoNestedTryCatch());
            ktox::println(demoSafeDivide(10, 2));
            ktox::println(demoMultipleCatches());
            ktox::println(demoIsBlank());
            ktox::println(demoPadStart());
            ktox::println(demoPadEnd());
            ktox::println(demoRemovePrefixSuffix());
            ktox::println(demoRepeatString());
            ktox::println(demoLines());
            ktox::println(demoContains());
            ktox::println(demoSubstring());
            ktox::println(demoIndexOf());
            ktox::println(demoReversedString());
            ktox::println(demoTrimStartEnd());
            ktox::println(demoPair());
            ktox::println(demoWith());
            ktox::println(demoNewTakeUnless());
            ktox::println(demoLastOrNull());
            ktox::println(demoReversed());
            ktox::println(demoSortedWith());
            ktox::println(demoMultiInterface());
            ktox::println(demoCar());
            ktox::println(demoInvoke());
        }

    } // namespace example
} // namespace com
