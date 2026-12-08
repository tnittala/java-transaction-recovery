# Java Transaction Recovery

A Java key-value transaction manager that uses write-ahead logging to recover committed writes after simulated crashes.

Writes stay private until commit. A commit persists the write records and a commit marker before queuing updates to the data store. If a crash loses queued updates, recovery reconstructs committed values from the log. Once writes reach persistent storage, the manager advances the log truncation offset.

This is an educational database recovery simulator based on Georgia Tech CS 4440 coursework. Storage durability and crashes are modeled through interfaces; this is not a disk-backed database or a concurrent transaction engine.

## Run the demo

Requires a JDK (Java 11 or newer) and Maven. Run from the repository root:

```sh
mvn -q package
java -cp target/tests.jar cs4440.as2.demo.RecoveryDemo
```

The demo commits `balance=100`, crashes before the queued data write persists, and recovers the value from the log. It also checks that an uncommitted replacement disappears and that flushing recovered data allows log truncation.

```text
Before commit: balance=null
After commit: balance=100; stored table still empty=true
Crash: discarded pending data writes; retained log
After recovery: balance=100; uncommitted replacement discarded
After flush: log truncation offset=39, log end=39
Demo checks passed.
```

## Implementation

- **Buffered transactions:** per-transaction write sets separate pending changes from committed reads.
- **Binary log records:** length-prefixed write and commit records encode transaction IDs, keys, and values with `ByteBuffer`.
- **Redo recovery:** scan retained records, buffer writes by transaction, and replay only transactions with commit records.
- **Version tags:** log offsets identify writes and avoid replaying older values over newer persisted versions.
- **Log reclamation:** a `TreeSet` tracks outstanding write offsets; persistence callbacks advance the retained-log boundary.

The core implementation is [TransactionManager.java](src/cs4440/as2/TransactionManager.java). The [walkthrough](docs/LEARNING_GUIDE.md) traces the same demo through its methods and provides exercises.

## Verification

```sh
mvn -q package
java -Xmx1536m -jar target/tests.jar
```

The second command runs the supplied course crash/interleaving test harness and prints a JSON report. Inspect individual test outputs: the harness process exit code alone is not a reliable pass/fail signal. The original log simulator allocates a roughly 1 GB buffer, so the harness needs more memory than the small demo.

See [validation notes](docs/VALIDATION.md) for the verified results and scope.

## Assumptions and limits

- The log interface guarantees that each append is atomic and persistent. Torn disk writes and filesystem flush semantics are outside the model.
- Calls to the transaction manager are sequential. Interleaved transaction tests do not establish thread safety or serializable isolation.
- Recovery assumes a fresh manager instance and well-formed records. The original log simulator limits each record to 128 bytes.
- Reads expose the latest committed value; the assignment contract excludes reading a transaction's own pending writes.
- Passing the supplied tests is evidence within this simulation, not a proof of correctness under every storage model.

## Origin and attribution

The transaction manager was completed as part of Georgia Tech CS 4440 coursework. The course supplied the starter structure, storage/log interfaces, simulator drivers, and grading tests. This repository preserves the submitted transaction-manager implementation, including its original comments; the demo and learning documentation were added for this portfolio edition.

The supplied framework includes JGrade, JSON-java, and Apache library sources. Their existing notices and license files are preserved. See [ATTRIBUTION.md](ATTRIBUTION.md). No blanket license is applied to course-provided material.
