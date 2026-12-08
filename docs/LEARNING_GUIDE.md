# Learn the recovery system

## 1. The problem: a successful write can still disappear

Imagine saving a balance of 100. The application says the transaction committed, but the data store has only queued the write. A crash erases that queue. Without another durable record, the balance disappears.

This manager writes a durable log before handing data updates to storage. After a crash, it uses that log to reconstruct committed changes. This is write-ahead logging (WAL) with redo recovery.

The simulated durable log survives a modeled crash because the demo keeps its log object. It does not survive actually terminating the Java process. A real implementation would need disk persistence and stronger failure handling.

## 2. Follow one transaction

Open `src/cs4440/as2/TransactionManager.java` alongside this guide.

| Step | Method | What changes |
| --- | --- | --- |
| Begin transaction 1 | `start(1)` | An empty write set is created. |
| Set key 7 to `100` | `write(1, 7, bytes)` | The pending write set changes; committed reads still return null. |
| Commit | `commit(1)` | Append a WRITE record, append a COMMIT record, then queue the data write and update the committed read cache. |
| Crash before data flush | Demo storage `crash()` | Pending data writes disappear; log bytes survive. |
| Restart | New manager's `initAndRecover()` | Read persisted data, scan the log, and requeue committed writes. |
| Flush | Demo storage `flush(manager)` | Persist the recovered write, then notify `writePersisted()`. |

The order inside `commit()` matters: a data update is not exposed until its log records and commit marker have been appended successfully.

## 3. Three places a value can live

1. **Pending write set:** private to an uncommitted transaction; lost with the manager instance after a crash.
2. **Committed cache (`latestValues`):** serves reads, including values whose data writes are not yet persistent.
3. **Persistent data table:** survives simulated crashes; can lag behind the cache.

The log bridges the gap between the second and third places.

Try this question before reading on: if the cache already contains 100, why do we still need the log? Because the cache is memory belonging to the discarded manager; its value vanishes on restart.

## 4. Decode the bytes

`Record.serialize()` uses the following layout. `ByteBuffer` uses big-endian byte order by default.

| Record | Fields | Length |
| --- | --- | --- |
| WRITE | total length (4), type `W` (1), transaction ID (8), key (8), value length (2), value bytes | 23 + value length |
| COMMIT | total length (4), type `C` (1), transaction ID (8) | 13 |

For the UTF-8 value `100`, the write record is 26 bytes. The commit marker adds 13: the demo log ends at offset 39. The write's tag is offset 0, its position in the log.

There is also a START record format, but `start()` does not append it. Recovery groups WRITE records by transaction ID and waits for a COMMIT marker, so a start marker is not needed for that decision.

## 5. Decide what survives each crash

| Crash point | What recovery sees | Result |
| --- | --- | --- |
| Before any log append | No records for the transaction | No new value recovered. |
| After WRITE, before COMMIT | A pending write without a commit marker | Ignore that transaction. |
| After COMMIT, before data flush | Writes followed by a commit marker | Replay the transaction. |
| After some data writes persist | A mix of persisted values and retained log records | Compare tags and replay newer missing writes. |

This works within the log contract: one append either persists completely or fails without a partial record. It does not handle a half-written record from a real disk.

## 6. Why keep a sorted set of offsets?

Suppose writes at log offsets 0, 40, and 80 have been queued. If 40 persists first, the write at 0 still needs its log record. Truncation cannot advance past that oldest outstanding write.

`outstandingTags` is a `TreeSet<Long>`. `writePersisted()` removes the completed write's offset. If the set is nonempty, its smallest offset is the retention boundary. If every queued write is persistent, the boundary can advance to the log end.

Deletion from the log must not remove a record needed to reconstruct an update that storage could still lose.

## 7. Read the implementation in this order

1. `start`, `write`, `read`, `abort`: understand buffering and visibility.
2. `Record.serialize`, `Record.deserialize`: understand record framing.
3. `commit`: trace the durable ordering.
4. `initAndRecover`: follow `pending` until a commit marker arrives.
5. `writePersisted`: trace when old records become unnecessary.
6. `RecoveryDemo`: compare the model's durable and volatile state.

## 8. Exercises to make it yours

Make one change at a time, predict the outcome, then run the demo or tests.

1. **Visibility:** change the demo value from `100` to `250`. Predict the log end offset. Then try `1000` and explain why it changes.
2. **Abort:** add a transaction that writes a new balance and aborts. Check the balance before and after restart.
3. **Commit ordering:** in an experimental branch, fail a log append just before COMMIT. Verify recovery ignores the write. Restore the normal implementation afterward.
4. **Partial persistence:** commit two keys, flush only one, crash, and explain which record is still required.
5. **Defensive parsing:** add a test for an invalid record length before adding validation. This extends the original well-formed-record assumption.
6. **Independent extension:** replace the demo's simulated log with a file-backed log. Investigate record framing, flush guarantees, checksums, and partial-write recovery before claiming real durability.

## Explain it out loud

Start with: "This is a simulated key-value transaction manager. It logs writes and a commit marker before queuing data updates. Recovery replays committed transactions, while persistence callbacks let it reclaim old log records."

Then be ready to answer: Why log first? Why is a commit marker necessary? Why can reads see committed data before it reaches the data table? What does a tag represent? Which failures does the simulator exclude?
