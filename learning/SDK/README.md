# SDK Lab — Java–C Inter-Process Communication

## Objective

Understand inter-process communication (IPC) between Java and C using standard streams and pipes, and develop a custom application protocol on top of an existing transport layer.

This laboratory does not include YAHAIRA, JSON, network sockets, or a fully implemented application protocol. The initial echo behavior simply verifies that the communication channel works.

The experiment must remain within the `learning` branch.

## Quick Start

Requirements:

- GCC with C11 support.
- JDK 21.
- Git Bash or an equivalent terminal.
- GCC and Java available in PATH.

From `learning/SDK`:

```bash
mkdir -p build

gcc -std=c11 -Wall -Wextra -Werror c/ipc.c c/main.c -o build/child.exe

javac -d build java/Ipc.java java/Main.java

java -cp build Main build/child.exe
```

On Linux, replace `build/child.exe` with `build/child` in the corresponding commands.

Enter any text to verify the initial echo behavior.

To terminate console input, use Ctrl+D in Bash or Ctrl+Z followed by Enter in CMD. If the Windows terminal does not deliver EOF correctly, try CMD.

There is no predefined shutdown command.

## Project Structure

| File | Responsibility |
|---|---|
| `c/ipc.h` | C transport interface. |
| `c/ipc.c` | C transport and framing implementation. |
| `c/main.c` | C application protocol and state management. |
| `java/Ipc.java` | Java transport and child process management. |
| `java/Main.java` | Java message construction and interpretation. |
| `GLOSSARY.md` | Quick-reference guide for independent research. |
| `SDK_doc.md` | Personal learning journal and technical explanations. |

## Implementation Tasks

Design and implement a custom protocol capable of:

- Initializing a fictional entity with position, velocity, and health.
- Retrieving its current state.
- Updating individual properties.
- Replacing its entire state.
- Requesting a simulation step.
- Handling unknown operations and invalid arguments.
- Requesting an orderly shutdown.

The message header, syntax, argument representation, operation identifiers, and semantics are intentionally undefined.

### C Entry Point

Implement the `handleMessage()` function in `c/main.c`.

### Java Entry Points

Implement the `encodeMessage()` and `handleMessage()` methods in `java/Main.java`.

Additional functions, classes, structures, and modifications to the application loops may be introduced whenever necessary.

## Existing Transport Contract

| Property | Specification |
|---|---|
| Encoding | UTF-8 |
| Frame delimiter | LF; C also accepts CRLF |
| Maximum payload | 4096 bytes |
| Embedded CR, LF, or NUL | Not allowed |
| Communication | Bidirectional |
| C standard output | Protocol messages only |
| C standard error | Diagnostic messages |
| Application protocol | Defined by the student |

The transport layer handles message transmission and framing but does not interpret application-level semantics.

`ipcReceive()` returns a message without its delimiter. `ipcSend()` appends LF and flushes the output stream.

Java uses `Ipc.send()` and `Ipc.receive()`. The latter returns `null` when the stream reaches EOF.

## Intentional Limitations

- C uses blocking reception.
- Java uses an independent receiving thread.
- C processes UTF-8 as bytes without validating its encoding.
- Java checks message length after reading a line from the trusted child process.
- No application-level message timeouts are implemented.
- Continuous simulation and concurrent reception in C belong to a later experiment.

If the child process terminates while Java is waiting for console input, provide EOF to the Java console as well.

This laboratory is an educational environment, not a production-ready transport implementation.

## Authorship and Learning Evidence

The initial laboratory infrastructure, transport implementation, function stubs, and reference material were generated with AI assistance.

The application protocol, implementation decisions, experiments, and technical conclusions are developed by the student.

The acquired knowledge must be documented in `SDK_doc.md`, including actual experimental results and any additional assistance received.