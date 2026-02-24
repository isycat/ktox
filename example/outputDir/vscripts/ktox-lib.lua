-- ktox-lib.lua
-- Runtime support library for Kotlin-to-Lua transpiled code.
-- Provides Lua equivalents of Kotlin standard-library scope functions.

-- Kotlin `also`: calls fn with obj, then returns obj.
function ktox_also(obj, fn)
    fn(obj)
    return obj
end

-- Kotlin `let`: calls fn with obj, returns the result of fn.
function ktox_let(obj, fn)
    return fn(obj)
end

-- Kotlin `takeIf`: returns obj if fn(obj) is truthy, otherwise returns nil.
function ktox_takeIf(obj, fn)
    if fn(obj) then
        return obj
    end
    return nil
end
