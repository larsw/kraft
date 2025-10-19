# Kraft - Raft Consensus in Kotlin

[![Build and Test](https://github.com/larsw/kraft/actions/workflows/build.yml/badge.svg)](https://github.com/larsw/kraft/actions/workflows/build.yml)
[![License](https://img.shields.io/badge/License-Apache%202.0-blue.svg)](https://opensource.org/licenses/Apache-2.0)

A reactive, idiomatic Kotlin implementation of the [Raft consensus algorithm](https://raft.github.io/).

## Features

- ✅ **Solid Raft Implementation**: Complete implementation of leader election, log replication, and safety properties
- ✅ **Reactive**: Built with Kotlin coroutines, Reactor, and Arrow-KT for functional, reactive programming
- ✅ **Type-Safe**: Leverages Kotlin's type system with value classes and Arrow-KT's Either/Option for error handling
- ✅ **Modular**: Clean SPI design allows pluggable storage and transport implementations
- ✅ **Well-Tested**: Comprehensive test suite using Kotest with property-based testing
- ✅ **Documented**: Full KDoc documentation and generated API docs via Dokka

## Modules

- **kraft-bom**: Bill of Materials for dependency management
- **kraft-spi**: Service Provider Interfaces - core abstractions and domain model
- **kraft-core**: Core Raft consensus implementation
- **kraft-transport-ktor-http**: HTTP transport using Ktor (coming soon)
- **kraft-transport-ktor-grpc**: gRPC transport using Ktor (coming soon)

## Quick Start

### Maven

Add the BOM to your dependency management:

```xml
<dependencyManagement>
    <dependencies>
        <dependency>
            <groupId>io.github.larsw.kraft</groupId>
            <artifactId>kraft-bom</artifactId>
            <version>0.1.0-SNAPSHOT</version>
            <type>pom</type>
            <scope>import</scope>
        </dependency>
    </dependencies>
</dependencyManagement>
```

Then add the dependencies you need:

```xml
<dependencies>
    <dependency>
        <groupId>io.github.larsw.kraft</groupId>
        <artifactId>kraft-core</artifactId>
    </dependency>
</dependencies>
```

### Basic Usage

```kotlin
import io.github.larsw.kraft.core.RaftConfig
import io.github.larsw.kraft.core.RaftNode
import io.github.larsw.kraft.core.storage.*
import io.github.larsw.kraft.spi.NodeId
import arrow.core.getOrElse
import kotlinx.coroutines.runBlocking

fun main() = runBlocking {
    // Configure the Raft node using smart constructors
    val node1 = NodeId.of("node-1").getOrElse { error("Invalid node ID") }
    val node2 = NodeId.of("node-2").getOrElse { error("Invalid node ID") }
    val node3 = NodeId.of("node-3").getOrElse { error("Invalid node ID") }

    val config = RaftConfig.of(
        nodeId = node1,
        clusterNodes = setOf(node1, node2, node3)
    ).getOrElse { error("Invalid config: $it") }

    // Create storage implementations
    val stateStorage = InMemoryStateStorage()
    val logStorage = InMemoryLogStorage()
    val stateMachine = SimpleStateMachine()

    // Create transport (you'll need to implement RaftTransport)
    // val transport = YourTransportImplementation()

    // Create and start the Raft node
    // val node = RaftNode(config, stateStorage, logStorage, stateMachine, transport, this)
    // node.start()

    // Submit commands (only works on leader)
    // node.submitCommand("SET key value".toByteArray())
}
```

## Architecture

### Domain Model

Kraft uses Kotlin's `value class` with Arrow-KT smart constructors for type-safe domain primitives:

- **NodeId**: Unique identifier for cluster nodes (wraps String in `stringValue`)
- **Term**: Raft term numbers (logical clock)
- **LogIndex**: Positions in the replicated log
- **LogEntry**: Individual log entries with term, index, and command

All value classes use smart constructors that return `Either<Error, Value>`:

```kotlin
val nodeId = NodeId.of("node-1") // Either<NodeIdError, NodeId>
val term = Term.of(5)            // Either<TermError, Term>
val index = LogIndex.of(10)      // Either<LogIndexError, LogIndex>
```

### Error Handling

Kraft embraces functional error handling using Arrow-KT's `Either` type instead of exceptions:

```kotlin
// Operations return Either<Error, Success>
val result: Either<LogStorageError, LogIndex> = logStorage.append(entry)

result.fold(
    ifLeft = { error -> println("Failed: $error") },
    ifRight = { index -> println("Success: $index") }
)
```

### State Machine

Implement your own state machine by extending the `StateMachine` interface:

```kotlin
class MyStateMachine : StateMachine<MyState> {
    override suspend fun apply(command: ByteArray): Either<StateMachineError, ByteArray> {
        // Apply command and return result
    }
    
    override suspend fun getState(): MyState {
        // Return current state
    }
    
    override suspend fun snapshot(): Either<StateMachineError, ByteArray> {
        // Create snapshot for log compaction
    }
    
    override suspend fun restore(snapshot: ByteArray): Either<StateMachineError, Unit> {
        // Restore from snapshot
    }
}
```

## Building from Source

Requirements:
- JDK 21 or later
- Maven 3.8+

```bash
# Build all modules
mvn clean install

# Run tests
mvn test

# Run ktlint formatting
mvn ktlint:format

# Generate documentation
mvn dokka:dokka
```

## Testing

Kraft uses Kotest for testing with multiple styles:

```kotlin
class MyTest : FunSpec({
    test("leader election should work") {
        // Test implementation
    }
    
    test("property: all nodes should converge") {
        checkAll(Arb.int(1..100)) { nodes ->
            // Property-based test
        }
    }
})
```

## Roadmap

- [x] Core Raft implementation
- [x] In-memory storage implementations
- [ ] HTTP transport with Ktor
- [ ] gRPC transport with Ktor
- [ ] Persistent storage implementations
- [ ] Log compaction and snapshots
- [ ] Membership changes
- [ ] Performance benchmarks
- [ ] Production-ready examples

## Contributing

Contributions are welcome! Please feel free to submit a Pull Request.

## License

This project is licensed under the Apache License 2.0 - see the LICENSE file for details.

## References

- [Raft Paper](https://raft.github.io/raft.pdf)
- [Raft Visualization](https://raft.github.io/)
- [Arrow-KT Documentation](https://arrow-kt.io/)
- [Kotlin Coroutines Guide](https://kotlinlang.org/docs/coroutines-guide.html)

## Acknowledgments

Inspired by the excellent work on:
- [etcd](https://etcd.io/) - Distributed reliable key-value store
- [Consul](https://www.consul.io/) - Service mesh solution
- Various other Raft implementations in the community
