# Kraft - a Raft implementation in Kotlin.

I would like to create a reusable Raft consensus library for Kotlin.

## Main goals

* It should be a solid implementation of the Raft consensus algorithm.
* It should be reactive; Use Reactor, Kotlin suspend functions and Arrow-KT Effect/Raise DSL.
* It should have create DX; Kotlin-idiomatic ergonomics, but use Arrow-KT.

## Main instructions

It should use Maven.
The group id should be: io.github.larsw.kraft.
The root module is named kraft-parent.
The're should be a Bill of Materials module; kraft-bom.
The're should be a core module: kraft-core.
The're should be a SPI module: kraft-spi.
The're should be appropriate modules for the transports we are going to implement (TBD).
It should use Arrow-KT; Option, Either and Effect and the Raise DSL where appropriate instead
of exception-driven development.

## Testing
* There should be an extensive set of unit and integration tests.
* The latest version of Kotest should be used.
* The FunSpec style should primarily be used.
* Kotest's property-based testing extension should be used where it is appropriate.
* For integration tests, Testcontainers *can* be used if appropriate.

## Code quality

* It should use the latest version of Ktlint to lint the code.
* prefer named domain concepts using Kotlin's 'value class' concept instead of using primitive types.
* Compose 'value class'es into data classes if necessary and prefer immutable data structures.

## Documentation

* It should use KDoc and Dokka to document the code.
* If appropriate, use AsciiDoc for more thorough documentation.

## CI/CD

* It should have appropriate Github Actions set up for building, testing and publishing.
* The publishing of Maven packages should be to the same github repository as the code should reside: github.com/larsw/kraft

## Transports

* There should be a gRPC transport.
* There should be a HTTP transport.
* These transports should be implemented with the latest Ktor version.