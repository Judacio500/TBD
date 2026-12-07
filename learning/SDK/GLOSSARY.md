# SDK Lab — Quick Reference Glossary

This document translates common implementation intentions into programming concepts, functions, classes, and methods that can be independently researched.

Find what you want to accomplish in the first column, then consult the corresponding Java 21 or C11 documentation.

The listed APIs are suggestions and alternatives, not mandatory implementation requirements. This glossary does not provide a complete protocol implementation.

## 1. Protocol Design — Language Independent

| How do I...? | Concept | Description |
|---|---|---|
| Determine where a message ends | Framing, delimiter | Establishes message boundaries. Already handled through LF in this laboratory. |
| Distinguish different operations | Header, opcode, dispatcher | Identifies the purpose of a message and selects the appropriate behavior. |
| Represent arguments | Serialization, grammar, delimiters | Defines how values are represented, separated, and escaped. |
| Validate incoming messages | Syntactic and semantic validation | Checks argument count, types, ranges, and meaning before modifying state. |
| Update individual properties | Patch, partial update | Modifies selected properties without replacing the entire state. |
| Replace the entire state | Snapshot, full replacement | Represents a complete state rather than individual changes. Define the meaning of omitted fields. |
| Associate a response with a request | Correlation ID | Optional identifier connecting a response to its original request. |
| Report an invalid operation | Application error | Represents a protocol-level failure without necessarily indicating a transport failure. |
| Terminate communication correctly | Shutdown, EOF | Distinguishes an application-level shutdown request from the physical closure of a stream. |

## 2. Java — Message Construction and Interpretation

| How do I...? | Class or method | Description |
|---|---|---|
| Remove surrounding whitespace | `String.strip()` | Removes leading and trailing whitespace according to Unicode rules. Use only where allowed by the protocol. |
| Split a message into fields | `String.split(regex, limit)` | Splits a string using a regular expression. A limit of `-1` preserves trailing empty fields. |
| Locate a character or substring | `String.indexOf()` | Returns the position of a matching character or substring. |
| Extract part of a message | `String.substring()` | Extracts a portion of a string. Validate indices before use. |
| Compare message types | `String.equals()` | Compares string contents. Do not use `==` for content comparison. |
| Dispatch operations | `switch` | Selects a behavior according to a value. |
| Convert text into an integer | `Integer.parseInt()`, `Long.parseLong()` | Converts text into an integer. Invalid or out-of-range input may produce `NumberFormatException`. |
| Convert text into a floating-point number | `Float.parseFloat()`, `Double.parseDouble()` | Converts textual numeric representations into floating-point values. |
| Reject non-finite numbers | `Float.isFinite()`, `Double.isFinite()` | Detects and rejects infinity and NaN. |
| Construct a message | `StringBuilder.append()` | Builds a string through repeated concatenation. |
| Format a message | `String.format()` | Produces formatted strings. Consider `Locale.ROOT` for consistent numeric formatting. |
| Represent an entity | `class`, `record` | Groups related properties. Records are useful for data representations rather than directly mutable fields. |
| Associate keys with values | `Map`, `HashMap` | Provides dictionary-like data structures through methods such as `put()`, `get()`, and `containsKey()`. |
| Determine the encoded message size | `String.getBytes(StandardCharsets.UTF_8)` | Returns UTF-8 bytes rather than the UTF-16 code units reported by `String.length()`. |
| Handle invalid arguments | `try/catch`, `IllegalArgumentException` | Supports validation and error handling. |
| Handle communication failures | `IOException` | Represents failures during input and output operations. |

Ordinary `HashMap` instances are not inherently thread-safe.

## 3. C — Message Interpretation and State Management

| How do I...? | Function or concept | Description |
|---|---|---|
| Compare two strings | `strcmp()` — `string.h` | Returns zero when both strings contain equal values. |
| Compare a limited number of characters | `strncmp()` — `string.h` | Compares strings up to a specified length. Also verify field boundaries when matching prefixes. |
| Locate a delimiter | `strchr()` — `string.h` | Returns a pointer to a matching character or `NULL`. |
| Locate a substring | `strstr()` — `string.h` | Searches for a substring within another string. |
| Split text into tokens | `strtok()` — `string.h` | Tokenizes and modifies a mutable string. Uses internal state and does not preserve empty fields. |
| Determine string length | `strlen()` — `string.h` | Returns the number of bytes before the terminating NUL character. |
| Traverse a message manually | Pointers, `size_t` | Allows direct examination of individual bytes and ranges without modifying the original message. |
| Copy a specific number of bytes | `memcpy()` — `string.h` | Copies a specified number of bytes. Does not automatically append a string terminator. |
| Convert text into a signed integer | `strtol()` — `stdlib.h` | Converts text while allowing validation through an end pointer and range checks. |
| Convert text into an unsigned integer | `strtoul()` — `stdlib.h` | Converts text into an unsigned integer. Explicitly validate signs if negative input is forbidden. |
| Detect conversion range errors | `errno`, `ERANGE` — `errno.h` | Helps identify numeric overflow or underflow during conversions. |
| Convert text into floating-point values | `strtof()`, `strtod()` — `stdlib.h` | Converts text while allowing validation through an end pointer. |
| Reject non-finite floating-point values | `isfinite()` — `math.h` | Identifies finite values and excludes NaN and infinity. |
| Construct a response safely | `snprintf()` — `stdio.h` | Formats text into a bounded buffer. Check the return value for errors and truncation. |
| Represent an entity | `struct` | Groups related properties into a single data structure. |
| Preserve state between messages | Variable scope and storage duration | Determines whether data survives successive function calls. |
| Represent operation identifiers | `enum` | Defines named integer constants for internal operation identifiers. |
| Dispatch operations | `switch` | Selects the behavior associated with an operation. |
| Send a response to Java | `ipcSend()` — `ipc.h` | Uses the existing transport endpoint and returns an `IPC_STATUS`. |
| Write diagnostic information | `fprintf(stderr, ...)` — `stdio.h` | Writes diagnostic output without interfering with protocol messages. Use a constant format string. |

### Important C Considerations

- Do not pass the original `const char *` message directly to functions that modify their input.
- Always verify pointers before dereferencing them.
- Respect buffer capacities and NUL termination.
- Validate numeric conversions before modifying application state.
- Distinguish partially parsed numbers from fully valid numeric arguments.
- Check the return values of transport and formatting functions.

## 4. Java–C Transport Infrastructure

These mechanisms are already implemented. Research them to understand the infrastructure beneath the application protocol.

| How does the laboratory...? | API or concept | Description |
|---|---|---|
| Create a child process | `ProcessBuilder`, `start()` | Configures and launches an external executable. |
| Represent the running process | `Process` | Provides access to child process streams and lifecycle management. |
| Write information to C | `Process.getOutputStream()` | Provides the stream connected to the child's standard input. |
| Read information from C | `Process.getInputStream()` | Provides access to the child's standard output. |
| Separate diagnostic messages | `redirectError(ProcessBuilder.Redirect.INHERIT)` | Redirects child diagnostics to the inherited standard error stream. |
| Encode outgoing text | `OutputStreamWriter` | Converts Java character data into bytes using a specified encoding. |
| Decode incoming text | `InputStreamReader` | Converts incoming bytes into characters. |
| Buffer outgoing messages | `BufferedWriter`, `write()` | Buffers character output before transmission. |
| Read complete lines | `BufferedReader.readLine()` | Reads a line, blocking until a line boundary or EOF becomes available. |
| Flush Java output | `flush()` | Forces buffered output toward the underlying stream. |
| Flush C output | `fflush(stdout)` | Flushes buffered standard output. |
| Read bytes in C | `getchar()` | Reads the next character from standard input or returns EOF. |
| Read bounded text in C | `fgets()` | Alternative input function that reads into a bounded character buffer. |
| Write strings in C | `fputs()` | Writes a string to a specified output stream. |
| Write individual characters | `fputc()` | Writes a single character to a specified output stream. |
| Detect stream errors | `ferror()` | Checks whether an error occurred on a C stream. |
| Receive messages concurrently | `Thread`, `start()` | Executes the Java receiving loop independently of the console input loop. |
| Wait for a thread to finish | `Thread.join()` | Blocks until another thread terminates. |
| Synchronize simultaneous writes | `synchronized` | Prevents concurrent execution of protected Java code by different threads using the same monitor. |
| Close the child's input | `Ipc.closeInput()` | Closes the Java writing endpoint, allowing C to observe EOF. |
| Check process status | `Process.isAlive()` | Determines whether the child process is still running. |
| Wait for process termination | `Process.waitFor()` | Waits for the child process to terminate. |
| Force process termination | `Process.destroyForcibly()` | Requests forced termination of the child process. |

Flushing a stream does not guarantee that the receiving application has already interpreted or processed the message.

## 5. Concepts for Future Experiments

| Concept | Description |
|---|---|
| Blocking I/O | An input or output operation that waits until it can proceed. |
| Non-blocking I/O | Allows execution to continue when an operation cannot immediately proceed. |
| Producer-consumer pattern | Separates the production and consumption of messages or work items. |
| Message queue | Stores pending messages until they can be processed. |
| Mutex | Protects shared resources against conflicting concurrent access. |
| Race condition | Occurs when behavior depends on the timing of concurrent operations. |
| Deadlock | Occurs when execution cannot proceed because of unresolved dependencies between operations. |
| Monotonic clock | Measures elapsed time without being affected by ordinary wall-clock adjustments. |
| Backpressure | Occurs when a producer generates data faster than a consumer can process it. |
| Fixed timestep | Advances a simulation using a consistent logical time interval. |

These concepts will become particularly relevant when implementing continuous simulation and concurrent message reception in C.

They are not required to complete the initial protocol experiment.

## 6. Troubleshooting

| Symptom | What should I investigate? |
|---|---|
| No response arrives | Output flushing, missing LF, process status, and blocking operations. |
| The application stops progressing | Blocking reads, EOF handling, and whether both endpoints are waiting for each other. |
| Diagnostic messages appear as protocol messages | Check whether C is writing logs to `stdout` instead of `stderr`. |
| Empty arguments disappear | Default `String.split()` behavior and the limitations of `strtok()`. |
| C crashes while interpreting messages | Invalid pointers, buffer boundaries, indices, and NUL termination. |
| Invalid numbers are accepted | Partial conversion, overflow, underflow, missing range checks, NaN, or infinity. |
| Decimal formatting is inconsistent | Locale-dependent numeric formatting and parsing. |
| Special characters produce unexpected lengths | Differences between UTF-8 bytes and character representations. |
| Java remains active after C terminates | Java may still be blocked while reading console input. Provide EOF to the console. |
| Short messages work but long messages fail | The 4096-byte frame limit, buffer capacities, and accidental truncation. |
| Responses appear in an unexpected order | Concurrent execution and application-level message ordering. |

## Implementation Boundary

The initial application-level entry points are:

- C: `handleMessage()`
- Java: `encodeMessage()`
- Java: `handleMessage()`

The transport infrastructure does not understand the meaning of application messages.

Additional functions, classes, and structures may be introduced as necessary. Modifying `ipc.c` or `Ipc.java` is not required for the first phase of this experiment.