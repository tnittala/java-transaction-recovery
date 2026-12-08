# Validation

Validated locally on December 8, 2026.

- `mvn -q package`: build succeeded.
- `java -Xmx1536m -jar target/tests.jar`: all 14 supplied test entries reported `TEST SUCCEEDED`, including transaction visibility, crash recovery, interleaved transactions, large transactions, and coupled writes.
- `java -cp target/tests.jar cs4440.as2.demo.RecoveryDemo`: all explicit demo checks passed; the final log end and truncation offset were both 39.

The demo checks visibility before/after commit, delayed storage persistence, recovery of the committed value, loss of an uncommitted replacement, and log reclamation after flushing recovered data.

The supplied test classes were also run directly through JUnit with assertions enabled; all 14 tests passed. This gives test failures a nonzero process exit code. The original course harness instead emits a JSON report that must be inspected.

```sh
java -ea -Xmx1536m -cp target/tests.jar org.junit.runner.JUnitCore cs4440.as2.driver.TransactionManagerTests cs4440.as2.driver.InterleavedTransactionManagerTests
```

The transaction-manager source is preserved byte-for-byte in the local portfolio copy from the coursework folder (Git may normalize line endings on checkout). Published portfolio additions consist of the demo, documentation, and ignore rules. The supplied framework tests and interfaces are retained unchanged.

These checks exercise the simulator's storage contracts. They do not verify real disk durability, concurrent access, malformed records, or crash recovery across actual process termination.
