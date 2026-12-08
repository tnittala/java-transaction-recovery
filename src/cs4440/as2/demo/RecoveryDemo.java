package cs4440.as2.demo;

import cs4440.as2.TransactionManager;
import cs4440.as2.interfaces.LogManager;
import cs4440.as2.interfaces.StorageManager;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;

/** Small deterministic demo; durability is simulated by retaining selected objects. */
public final class RecoveryDemo {
    public static void main(String[] args) {
        MemoryLog log = new MemoryLog();
        DelayedStorage storage = new DelayedStorage();
        TransactionManager manager = new TransactionManager();
        manager.initAndRecover(storage, log);
        manager.start(1);
        manager.write(1, 7, bytes("100"));
        require(manager.read(1, 7) == null, "Uncommitted write became visible");
        System.out.println("Before commit: balance=" + value(manager.read(1, 7)));
        manager.commit(1);
        require(Arrays.equals(manager.read(1, 7), bytes("100")), "Commit not visible");
        require(storage.persisted.isEmpty(), "Demo must crash before persistence");
        System.out.println("After commit: balance=" + value(manager.read(1, 7))
                + "; stored table still empty=" + storage.persisted.isEmpty());

        manager.start(2);
        manager.write(2, 7, bytes("999"));
        storage.crash();
        System.out.println("Crash: discarded pending data writes; retained log");
        manager = new TransactionManager();
        manager.initAndRecover(storage, log);
        require(Arrays.equals(manager.read(3, 7), bytes("100")), "Recovery lost committed value");
        System.out.println("After recovery: balance=" + value(manager.read(3, 7))
                + "; uncommitted replacement discarded");

        storage.flush(manager);
        require(Arrays.equals(storage.persisted.get(7L).value, bytes("100")), "Flush failed");
        require(log.getLogTruncationOffset() == log.getLogEndOffset(), "Log was not reclaimed");
        System.out.println("After flush: log truncation offset=" + log.getLogTruncationOffset()
                + ", log end=" + log.getLogEndOffset());
        System.out.println("Demo checks passed.");
    }

    private static byte[] bytes(String text) { return text.getBytes(StandardCharsets.UTF_8); }
    private static String value(byte[] data) {
        return data == null ? "null" : new String(data, StandardCharsets.UTF_8);
    }
    private static void require(boolean condition, String message) {
        if (!condition) { throw new IllegalStateException(message); }
    }

    private static final class MemoryLog implements LogManager {
        private final ByteArrayOutputStream data = new ByteArrayOutputStream();
        private int truncationOffset;
        public int getLogEndOffset() { return data.size(); }
        public int getLogTruncationOffset() { return truncationOffset; }
        public int appendLogRecord(byte[] record) {
            int offset = data.size();
            data.write(record, 0, record.length);
            return offset;
        }
        public byte[] readLogRecord(int offset, int size) {
            if (offset < truncationOffset || size < 0 || offset > data.size() - size) {
                throw new IllegalArgumentException("Read outside retained log");
            }
            return Arrays.copyOfRange(data.toByteArray(), offset, offset + size);
        }
        public void setLogTruncationOffset(int offset) {
            if (offset < truncationOffset || offset > data.size()) {
                throw new IllegalArgumentException("Invalid truncation offset");
            }
            // Logical truncation: old bytes remain allocated but cannot be read.
            truncationOffset = offset;
        }
    }

    private static final class DelayedStorage implements StorageManager {
        private final HashMap<Long, TaggedValue> persisted = new HashMap<>();
        private final List<PendingWrite> pending = new ArrayList<>();
        public HashMap<Long, TaggedValue> readStoredTable() { return new HashMap<>(persisted); }
        public void queueWrite(long key, long tag, byte[] data) {
            pending.add(new PendingWrite(key, new TaggedValue(tag, data.clone())));
        }
        void crash() { pending.clear(); }
        void flush(TransactionManager manager) {
            List<PendingWrite> writes = new ArrayList<>(pending);
            pending.clear();
            for (PendingWrite write : writes) {
                persisted.put(write.key, write.value);
                manager.writePersisted(write.key, write.value.tag, write.value.value);
            }
        }
    }

    private static final class PendingWrite {
        final long key;
        final StorageManager.TaggedValue value;
        PendingWrite(long key, StorageManager.TaggedValue value) {
            this.key = key;
            this.value = value;
        }
    }
}
