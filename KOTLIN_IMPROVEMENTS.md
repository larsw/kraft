# Kotlin Idiom Improvements - Summary

## Changes Made to Address Feedback

### 1. ✅ Removed Unnecessary equals() and hashCode() from Data Classes

**Before:**
```kotlin
data class LogEntry(...) {
    override fun equals(other: Any?): Boolean { ... }
    override fun hashCode(): Int { ... }
}
```

**After:**
```kotlin
data class LogEntry(
    val term: Term,
    val index: LogIndex,
    val command: ByteArray,
) {
    // Only override for ByteArray since Kotlin data class doesn't handle it properly
    override fun equals(other: Any?): Boolean { ... }
    override fun hashCode(): Int { ... }
}
```

**Note:** LogEntry still needs custom equals/hashCode because `ByteArray` doesn't use structural equality by default in Kotlin data classes.

---

### 2. ✅ Replaced toString() with Public stringValue Property

**Before:**
```kotlin
@JvmInline
value class NodeId(val value: String) {
    init {
        require(value.isNotBlank()) { "NodeId must not be blank" }
    }
    override fun toString(): String = value
}
```

**After:**
```kotlin
@JvmInline
value class NodeId private constructor(
    val stringValue: String,  // Public property, no toString()
) {
    companion object {
        fun of(value: String): Either<NodeIdError, NodeId> = either {
            ensure(value.isNotBlank()) { NodeIdError.BlankValue }
            NodeId(value)
        }
    }
}
```

**Usage:**
```kotlin
val nodeId = NodeId.of("node-1").getOrNull()!!
println(nodeId.stringValue)  // Access the wrapped value directly
```

---

### 3. ✅ Arrow-KT Raise DSL with ensure() Instead of Manual Either Construction

**Before (Manual Either construction):**
```kotlin
@JvmInline
value class Term private constructor(val value: Long) {
    companion object {
        fun of(value: Long): Either<TermError, Term> =
            if (value < 0) {
                TermError.NegativeValue(value).left()
            } else {
                Term(value).right()
            }
    }
}
```

**After (Raise DSL with ensure):**
```kotlin
@JvmInline
value class Term private constructor(val value: Long) : Comparable<Term> {
    companion object {
        val ZERO = Term(0)

        fun of(value: Long): Either<TermError, Term> = either {
            ensure(value >= 0) { TermError.NegativeValue(value) }
            Term(value)
        }
    }
}
```

**Benefits:**
- More declarative - `ensure()` reads like a precondition
- Automatically raises errors in the Either context
- Composable with `.bind()` for chaining operations
- Works seamlessly with Arrow's Raise DSL

---

### 4. ✅ All Error Types Extend kotlin.Error

**Before (sealed interface):**
```kotlin
sealed interface TermError {
    data class NegativeValue(val value: Long) : TermError
}
```

**After (sealed class extending Error):**
```kotlin
sealed class TermError : Error() {
    data class NegativeValue(val value: Long) : TermError() {
        override val message: String = "Term must be non-negative, but was $value"
    }
}
```

**Benefits:**
- Proper inheritance from `kotlin.Error`
- Custom error messages via `message` property
- Stack traces when needed
- Better debugging experience
- Follows Kotlin conventions for error hierarchies

---

## Files Updated

### Domain Model (kraft-spi)
1. **NodeId.kt** - Smart constructor with `stringValue` + `ensure()`
2. **Term.kt** - Smart constructor with `ensure()` + extends Error
3. **LogIndex.kt** - Smart constructor with `ensure()` + extends Error
4. **LogEntry.kt** - Kept necessary equals/hashCode for ByteArray

### Storage SPIs (kraft-spi)
5. **LogStorage.kt** - `LogStorageError` extends Error
6. **StateStorage.kt** - `StateStorageError` extends Error
7. **StateMachine.kt** - `StateMachineError` extends Error

### Transport SPI (kraft-spi)
8. **RaftTransport.kt** - `TransportError` extends Error

### RPC Messages (kraft-spi)
9. **RequestVote.kt** - `RequestVoteError` extends Error
10. **AppendEntries.kt** - `AppendEntriesError` extends Error

### Core (kraft-core)
11. **RaftConfig.kt** - Smart constructor with `ensure()` + extends Error
12. **RaftNode.kt** - `RaftNodeError` extends Error

### Tests (Updated to use smart constructors)
13. **NodeIdTest.kt**
14. **TermTest.kt**
15. **LogIndexTest.kt**
16. **RaftConfigTest.kt**

### Documentation
17. **README.md** - Updated examples to show smart constructor usage

---

## Benefits of These Changes

### 1. **More Idiomatic Kotlin**
- Leverages Kotlin's built-in data class features
- Uses value classes properly without Java-style overrides
- Public properties instead of methods for simple accessors
- Proper error hierarchies extending `kotlin.Error`

### 2. **Better Error Handling with Raise DSL**
- `either {}` block creates Either context
- `ensure()` for precondition checking
- `.bind()` for unwrapping and propagating errors
- `raise()` for explicit error raising
- Composable and readable error handling

### 3. **Type Safety**
- Private constructors prevent invalid instances
- Smart constructors are the only way to create instances
- Sealed error hierarchies make error types explicit
- All errors properly typed and extend Error

### 4. **Better Composability**
- `Either` composes with other Arrow-KT constructs
- Raise DSL allows imperative-style with functional guarantees
- Can use `.bind()` to chain multiple Either operations
- Plays well with functional programming patterns

---

## Example: Full Usage Pattern with Raise DSL

```kotlin
import arrow.core.raise.either
import io.github.larsw.kraft.spi.*
import io.github.larsw.kraft.core.*

fun createRaftCluster() = either {
    // All smart constructors use either {} and ensure()
    val node1 = NodeId.of("node-1").bind()
    val node2 = NodeId.of("node-2").bind()
    val node3 = NodeId.of("node-3").bind()

    // RaftConfig also uses ensure() for validation
    val config = RaftConfig.of(
        nodeId = node1,
        clusterNodes = setOf(node1, node2, node3)
    ).bind()

    // Access string value directly
    println("Node ID: ${node1.stringValue}")
    
    // All errors automatically propagate via .bind()
    config
}

// Returns Either<Error, RaftConfig> - all errors extend kotlin.Error
val result = createRaftCluster()
```

---

## Error Types - All Extending kotlin.Error

```kotlin
// Domain errors
sealed class NodeIdError : Error()
sealed class TermError : Error()
sealed class LogIndexError : Error()
sealed class RaftConfigError : Error()

// Storage errors
sealed class LogStorageError : Error()
sealed class StateStorageError : Error()
sealed class StateMachineError : Error()

// Transport errors
sealed class TransportError : Error()

// RPC errors
sealed class RequestVoteError : Error()
sealed class AppendEntriesError : Error()

// Node errors
sealed class RaftNodeError : Error()
```

All errors:
- ✅ Extend `kotlin.Error`
- ✅ Override `message` property for descriptive error messages
- ✅ Support `cause` for error chaining where applicable
- ✅ Are sealed for exhaustive when expressions

---

## Raise DSL Patterns Used

### Pattern 1: ensure() for preconditions
```kotlin
fun of(value: Long): Either<TermError, Term> = either {
    ensure(value >= 0) { TermError.NegativeValue(value) }
    Term(value)
}
```

### Pattern 2: bind() for chaining
```kotlin
fun createNode() = either {
    val nodeId = NodeId.of("node-1").bind()
    val config = RaftConfig.of(nodeId, setOf(nodeId)).bind()
    // If either fails, error propagates automatically
}
```

### Pattern 3: raise() for explicit errors
```kotlin
suspend fun submitCommand(command: ByteArray) = either {
    when (state) {
        Leader -> replicateCommand(command).bind()
        else -> raise(RaftNodeError.NotLeader(currentLeader))
    }
}
```

All patterns compose naturally and provide excellent error handling without try-catch!
