# Kraft gRPC Transport

This module provides a gRPC-based network transport implementation for the Kraft Raft consensus library.

## Overview

The gRPC transport uses [gRPC](https://grpc.io/) and Protocol Buffers for efficient binary communication between Raft nodes. It implements the `RaftTransport` interface defined in the `kraft-spi` module.

## Features

- **Efficient Binary Protocol**: Uses Protocol Buffers for compact message serialization
- **Type-Safe**: Leverages Kotlin's type system and Arrow-KT for error handling
- **Coroutine-Based**: Fully asynchronous using Kotlin coroutines
- **Configurable Timeouts**: Supports configurable request and shutdown timeouts
- **Automatic Channel Management**: Manages gRPC channels to peer nodes automatically

## Usage

### Configuration

Create a `GrpcTransportConfig` for each node in your cluster:

```kotlin
val nodeId = NodeId.of("node-1").getOrNull()!!

val config = GrpcTransportConfig(
    nodeId = nodeId,
    host = "0.0.0.0",
    port = 50051,
    peerAddresses = mapOf(
        NodeId.of("node-2").getOrNull()!! to GrpcAddress("localhost", 50052),
        NodeId.of("node-3").getOrNull()!! to GrpcAddress("localhost", 50053)
    ),
    requestTimeout = 5.seconds,
    shutdownTimeout = 10.seconds
)
```

### Creating a Transport

```kotlin
val transport = GrpcRaftTransport(config)
```

### Creating a Transport with `RaftTransportFactory`

`RaftTransportFactory` finds the transport on the classpath and configures it from system properties:

| Property | Required | Example |
|---|---|---|
| `kraft.transport.grpc.node-id` | Yes | `node-1` |
| `kraft.transport.grpc.port` | Yes | `50051` |
| `kraft.transport.grpc.peers` | Yes, may be empty | `node-2=localhost:50052,node-3=localhost:50053` |
| `kraft.transport.grpc.host` | No, defaults to `0.0.0.0` | `127.0.0.1` |

Set them before creating the transport:

```kotlin
val transport = RaftTransportFactory().createTransport()
```

A missing or invalid property makes `createTransport()` throw a `ServiceConfigurationError`. The timeouts
use their defaults; use `GrpcRaftTransport(config)` to change them.

### Registering Handlers

Register handlers for incoming RPC requests:

```kotlin
transport.onRequestVote { request ->
    // Process the request and return a response
    RequestVoteResponse(
        term = request.term,
        voteGranted = true
    )
}

transport.onAppendEntries { request ->
    // Process the request and return a response
    AppendEntriesResponse(
        term = request.term,
        success = true,
        matchIndex = request.prevLogIndex + request.entries.size.toLong()
    )
}
```

### Starting the Transport

```kotlin
transport.start().fold(
    { error -> println("Failed to start: ${error.message}") },
    { println("Transport started successfully") }
)
```

### Sending RPCs

```kotlin
val targetNode = NodeId.of("node-2").getOrNull()!!

// Send RequestVote
val voteRequest = RequestVoteRequest(
    term = Term.of(1).getOrNull()!!,
    candidateId = nodeId,
    lastLogIndex = LogIndex.ZERO,
    lastLogTerm = Term.ZERO
)

transport.sendRequestVote(targetNode, voteRequest).fold(
    { error -> println("RPC failed: ${error.message}") },
    { response -> println("Vote granted: ${response.voteGranted}") }
)

// Send AppendEntries
val appendRequest = AppendEntriesRequest(
    term = Term.of(1).getOrNull()!!,
    leaderId = nodeId,
    prevLogIndex = LogIndex.ZERO,
    prevLogTerm = Term.ZERO,
    entries = emptyList(),
    leaderCommit = LogIndex.ZERO
)

transport.sendAppendEntries(targetNode, appendRequest).fold(
    { error -> println("RPC failed: ${error.message}") },
    { response -> println("Success: ${response.success}") }
)
```

### Stopping the Transport

```kotlin
transport.stop().fold(
    { error -> println("Failed to stop: ${error.message}") },
    { println("Transport stopped successfully") }
)
```

## Protocol Buffers Schema

The gRPC service is defined in `src/main/proto/raft.proto` and includes:

- `RaftService`: The gRPC service with `RequestVote` and `AppendEntries` RPCs
- Message types for all Raft RPC requests and responses
- `LogEntry` message for log replication

## Dependencies

This module depends on:

- `kraft-spi`: For the transport interface and RPC types
- `grpc-java`:
- `grpc-kotlin-stub`: For Kotlin coroutine support in gRPC
- `grpc-netty`: For the gRPC runtime
- `protobuf-kotlin`: For Protocol Buffers support

## Testing

The module includes comprehensive tests:

- `ProtoMappersTest`: Tests conversion between Kraft types and Protocol Buffers
- `GrpcTransportPropertiesTest`: Tests configuration from system properties and `RaftTransportFactory`
- `GrpcRaftTransportTest`: Integration tests for end-to-end RPC communication

Run tests with:

```bash
mvn test
```

