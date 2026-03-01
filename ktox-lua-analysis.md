### Kotlin-Specific Logic in `ktox-lua` (Language-Agnostic)

The following components in the `ktox-lua` module perform purely Kotlin-specific analysis or deconstruction. While they are currently used for Lua transpilation, their logic is structurally independent of Lua and could be reused by any Kotlin-to-X compiler.

#### 1. High-Level Kotlin Pattern Analysis (`FileTranspiler.kt`)
*   **Transitive Annotation Scanning (`collectDota2Classes`)**: 
    Logic that identifies classes annotated with a specific marker or those that *inherit* from an annotated class. This is useful for any transpiler that needs to apply special logic to a class hierarchy (e.g., "all UI components").
*   **Compound Assignment Operator Detection (`collectOperatorOverloadClasses`)**: 
    A scanner for Kotlin `operator fun plusAssign`, `minusAssign`, etc. This is essential for target languages that do not automatically support `+=` syntax for custom types and require explicit method calls.
*   **Static/Singleton Context Resolution (`collectStaticReceivers`)**: 
    Identifies top-level `object` declarations and classes with `companion object`s. This determines if member calls should use static-style dispatch vs. instance-style dispatch in the target language.
*   **Literal Symbol Replacement (`collectReplacements`)**: 
    Builds a mapping of Kotlin symbols to literal string values based on annotations. Useful for inlining target-specific constants or intrinsics.

#### 2. Complex Expression Deconstruction (`ExpressionTranspiler.kt`)
*   **Null-Safe Chain Flattening (`NullSafeChain` & `extractNullSafeChain`)**: 
    Logic that deconstructs nested Kotlin null-safe accesses (e.g., `a?.b?.c ?: d`) into a structured list of "steps" and an optional "default". This is the standard way to lower Kotlin's null-safety into languages without a native `?.` operator.
*   **Implicit Return Analysis (`transpileStatementAsImplicitReturn`)**: 
    A sophisticated analyzer that identifies the "meaningful" last expression in a Kotlin block—correctly handling nested `if`, `when`, and `try/catch` structures—to transform it into an explicit return statement.
*   **Lambda Destructuring Detection (`hasDestructuringLambdaArg`)**: 
    Detects if a lambda uses destructuring (e.g., `{ (k, v) -> ... }`). This is frequently used to differentiate between iterating over a simple collection vs. a map/entry-set.

#### 3. Source Mapping Infrastructure (`LuaWriter.kt`)
*   **Sparse Mapping Accumulator**: 
    A generic system for tracking `(targetLine, sourceLine)` pairs while handling multi-line strings, block indentation, and structural keywords. This logic is target-agnostic and can be used to generate source maps for any text-based target language.

#### 4. Metadata & Configuration (`LuaClassMode.kt`)
*   **Class Lowering Strategy**: 
    The *concept* of an enum that switches between "Manual Construction" (constructor generated) and "Engine-Managed Construction" (instances created by a host environment) is a common requirement for Kotlin transpilers targeting specific frameworks or game engines.
