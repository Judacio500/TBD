# SDK — Learning Journal

**Author:** Juan David

**Topic:** Java–C inter-process communication (IPC) and application protocol design.

**Objective:** Understand the provided transport layer, design and implement an independent experimental protocol, and explain how the acquired knowledge can be applied to YAH Platform.

> The initial questionnaire was generated with AI assistance. All answers, design decisions, experimental results, and conclusions must be completed by the student.

## 1. Processes and Pipes

- What is the difference between a process and a thread?
    Threads are also known as lightweight processes because they share the same memory space and resources of a parent process, processes have their own program counter and memory.
- Do Java and C share the same memory space in this laboratory?
    They don't, C is technically a process generated and controlled by JVM, and ProcessBuilder method, so they are essentially different processes, that's why they need pipes to communicate, also if in this experiment C ran in a Thread provided by java then the answer would be yes

- What does `ProcessBuilder` do?
- What does the `Process` object represent?
- What are `stdin`, `stdout`, and `stderr`?
- How do these streams correspond to Java's `getOutputStream()`, `getInputStream()`, and `getErrorStream()`?
- Why should diagnostic logs use a separate channel?
- How does this IPC mechanism differ from sockets, shared memory, and JNI?

### My explanation

TODO

## 2. Transport, Framing, and Serialization

- What is the difference between transport, framing, serialization, and an application protocol?
- Why does a single write operation not necessarily correspond to a single complete read operation?
- How does this laboratory determine message boundaries?
- What are the implications of UTF-8 encoding, the 4096-byte limit, and the restriction on embedded CR, LF, and NUL characters?
- How are invalid messages handled?
- What are the responsibilities of `ipcSend`, `ipcReceive`, `Ipc.send`, and `Ipc.receive`?
- Which components are unaware of the application's protocol semantics?

### My explanation

TODO

## 3. Buffering, Blocking, and Process Lifecycle

- What do `flush()` and `fflush(stdout)` accomplish?
- What do these operations not guarantee?
- Under which circumstances do read operations block?
- Why does Java use a dedicated receiving thread?
- What limitations remain in the C implementation?
- What happens when a receiver stops consuming data?
- What is the difference between EOF, an empty message, a communication error, and a shutdown command?
- How is the child process started and terminated?
- What happens if C terminates while Java is waiting for console input?

### My explanation

TODO

## 4. Experimental Protocol Design

Document the protocol actually implemented in this experiment. JSON is not required.

### Message Structure

Describe the message representation, header, grammar, and argument format.

TODO

### Supported Operations

| Operation | Message format | Expected response |
|---|---|---|
| Initialization | TODO | TODO |
| State retrieval | TODO | TODO |
| Partial update | TODO | TODO |
| Full state replacement | TODO | TODO |
| Simulation step | TODO | TODO |
| Shutdown | TODO | TODO |

### Validation and Error Handling

- How are unknown operations handled?
- How are missing or invalid arguments detected?
- How does the receiver distinguish different message types?
- Is request-response correlation necessary for this protocol?

TODO

### Design Justification

Explain why this particular protocol was selected, including its advantages, limitations, and possible alternatives.

TODO

## 5. Implementation and State Management

- How are messages constructed and interpreted by the three provided function stubs?
- Where is the entity stored between messages?
- How is its state preserved throughout the process lifecycle?
- How are numeric conversions, buffer boundaries, and arguments validated before modifying the entity?
- What is the difference between updating an individual property and replacing the entire state?
- What implementation decisions were made, and why?

### My explanation and source code references

TODO

## 6. Experimental Results

Record actual observations rather than expected results alone. Include terminal output, commands, screenshots, or commit references whenever useful.

| Test case | Observed result | What I learned |
|---|---|---|
| Echo and multiple messages | TODO | TODO |
| Initialization and state retrieval | TODO | TODO |
| Partial and full updates | TODO | TODO |
| Simulation step | TODO | TODO |
| Unknown operations | TODO | TODO |
| Invalid arguments | TODO | TODO |
| Message length restrictions | TODO | TODO |
| Buffering behavior | TODO | TODO |
| Protocol shutdown and EOF | TODO | TODO |

### Most Significant Problem Encountered

Describe the problem, its symptoms, the debugging process, its root cause, and the implemented solution.

TODO

## 7. Applying the Knowledge to YAHAIRA

- Which parts of this laboratory could be conceptually reused in the production SDK?
- Which parts are exclusively educational?
- How could the experimental entity be replaced with YAHAIRA's authoritative world state?
- Why should memory addresses and raw C structures not be transmitted directly?
- What information must be preserved when serializing a `YAH_DICT`?
- What additional mechanisms are required to support continuous simulation, simultaneous command reception, and snapshot publication?
- Which of these concepts have already been experimentally validated, and which require further investigation?

### My conclusion

TODO

## 8. Authorship and References

### Initial AI-Generated Material

- Java and C transport infrastructure.
- Initial echo behavior.
- Application protocol function stubs.
- Laboratory README.
- Reference glossary.
- Learning journal questionnaire.

### Personal Contributions

TODO

### Additional Assistance Received

TODO

### Documentation and References Consulted

TODO

### Relevant Git Commits

TODO

### Experiment Dates

TODO