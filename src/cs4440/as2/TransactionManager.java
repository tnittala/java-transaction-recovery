package cs4440.as2;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.TreeSet; // for efficient insertion, removal, and maintaining sorted order

import cs4440.as2.interfaces.LogManager;
import cs4440.as2.interfaces.StorageManager;
import cs4440.as2.interfaces.StorageManager.TaggedValue;
import java.nio.ByteBuffer; // added new import

/**
 * You will implement this class.
 *
 * The implementation we have provided below performs atomic transactions but the changes are not durable.
 * Feel free to replace any of the data structures in your implementation, though the instructor solution includes
 * the same data structures (with additional fields) and uses the same strategy of buffering writes until commit.
 *
 * Your implementation need not be threadsafe, i.e. no methods of TransactionManager are ever called concurrently.
 *
 * You can assume that the constructor and initAndRecover() are both called before any of the other methods.
 */
public class TransactionManager {
	class WritesetEntry {
		public long key;
		public byte[] value;
		public long tag; // added this to make commit method cleaner
		public WritesetEntry(long key, byte[] value) {
			this.key = key;
			this.value = value;
			this.tag = -1;
		}
	}

	static class Record {
		public static final byte START = (byte) 'S';
		public static final byte WRITE = (byte) 'W';
		public static final byte COMMIT = (byte) 'C';
        public long txID;
        public byte type; // changed type from char to byte
        public long key;
        public byte[] value;

        public Record(long txID, byte type) { // for starts and commits
			this.txID = txID;
			this.type = type;
			this.key = 0;
			this.value = null;
		}

		public Record(long txID, long key, byte[] value) { // for writes
            this.txID = txID;
            this.type = WRITE;
            this.key = key;
            this.value = value;
        }

        public byte[] serialize() {
            // TODO: Implement serialization
			// length, type, txID, key, value length, value
			
			// calc lengths
			int val_len;
			if (value == null) {
				val_len = 0;
			} else {
				val_len = value.length;
			}
			
			int total_len;
			if (type == WRITE) {
				total_len = 4 + 1 + 8 + 8 + 2 + val_len; // all
			} else {
				total_len = 4 + 1 + 8; // total_len, type, txID for start and commit records
			}

			// convert to byte[] to return
			ByteBuffer b = ByteBuffer.allocate(total_len);
			b.putInt(total_len);
			b.put(type);
			b.putLong(txID);

			if (type == WRITE) {
				b.putLong(key);
				b.putShort((short) val_len);
				if (val_len > 0) {
					b.put(value);
				}
			}

			return b.array();

        }

		public static Record deserialize(byte[] bytes) {
			ByteBuffer b = ByteBuffer.wrap(bytes);

			int total_len = b.getInt();
			byte type = b.get();
			long txID = b.getLong();

			if (type == WRITE) {
				long key = b.getLong();
				int value_len = Short.toUnsignedInt(b.getShort());
				byte[] value = new byte[value_len];
				if (value_len > 0) {
					b.get(value);
				}
				return new Record(txID, key, value);
			} else if (type == START || type == COMMIT) {
				return new Record(txID, type);
			} else {
				throw new IllegalArgumentException("Unknow record type: " + (char) type); // just to have something for the else
			}
		}
    }

	/**
	  * Holds the latest value for each key.
	  */
	private HashMap<Long, TaggedValue> latestValues;
	/**
	  * Hold on to writesets until commit.
	  */
	private HashMap<Long, ArrayList<WritesetEntry>> writesets;

	private TreeSet<Long> outstandingTags = new TreeSet<>(); // fast recovery

	/**
	 * StorageManager and LogManager references for durability
	 */
	private StorageManager sm;
	private LogManager lm;

	public TransactionManager() {
		writesets = new HashMap<>();
		//see initAndRecover
		latestValues = null;
	}

	/**
	 * Prepare the transaction manager to serve operations.
	 * At this time you should detect whether the StorageManager is inconsistent and recover it.
	 */
	public void initAndRecover(StorageManager sm, LogManager lm) {
		// TODO: Implement recovery code here
		latestValues = sm.readStoredTable();
		this.sm = sm;
		this.lm = lm;

		HashMap<Long, ArrayList<WritesetEntry>> pending = new HashMap<>();

		int position  = lm.getLogTruncationOffset();
		int end = lm.getLogEndOffset();

		while (position < end) {
			byte[] lenBytes = lm.readLogRecord(position, 4);
			int record_len = ByteBuffer.wrap(lenBytes).getInt();

			byte[] record_bytes = lm.readLogRecord(position, record_len);
			Record r = Record.deserialize(record_bytes); // need to implement a deserialize funct

			if (r.type == Record.WRITE) {
				if (!pending.containsKey(r.txID)) {
					pending.put(r.txID, new ArrayList<>());
				}
				WritesetEntry e = new WritesetEntry(r.key, r.value);
				e.tag = position;
				pending.get(r.txID).add(e);
			} else if (r.type == Record.COMMIT) {
				ArrayList<WritesetEntry> writes = pending.get(r.txID);
				if (writes != null) {
					for (WritesetEntry w: writes) {
						TaggedValue exists = latestValues.get(w.key);

						if(exists == null || w.tag > exists.tag) {
							sm.queueWrite(w.key, w.tag, w.value);
							outstandingTags.add(w.tag);
							latestValues.put(w.key, new TaggedValue(w.tag, w.value));
						}
					}
					pending.remove(r.txID);
				}
			}

			position += record_len;
		}
	}

	/**
	 * Indicates the start of a new transaction. We will guarantee that txID always increases (even across crashes)
	 */
	public void start(long txID) {
		// TODO: Start a new transaction
		writesets.put(txID, new ArrayList<>());
		
		//Record sr = new Record(txID, Record.START);
		//lm.appendLogRecord(sr.serialize());
	}

	/**
	 * Returns the latest committed value for a key by any transaction.
	 */
	public byte[] read(long txID, long key) {
		TaggedValue taggedValue = latestValues.get(key);
		return taggedValue == null ? null : taggedValue.value;
	}

	/**
	 * Indicates a write to the database. Note that such writes should not be visible to read() 
	 * calls until the transaction making the write commits. For simplicity, we will not make reads 
	 * to this same key from txID itself after we make a write to the key. 
	 */
	public void write(long txID, long key, byte[] value) {
		ArrayList<WritesetEntry> writeset = writesets.get(txID);
		if (writeset == null) {
			writeset = new ArrayList<>();
			writesets.put(txID, writeset);
		}
		writeset.add(new WritesetEntry(key, value));
	}
	/**
	 * Commits a transaction, and makes its writes visible to subsequent read operations.\
	 */
	public void commit(long txID) {
		// TODO: Current code only writes to the in-memory latesValues. You need to add logging and persistence.
		ArrayList<WritesetEntry> writeset = writesets.get(txID);

		if (writeset == null || writeset.isEmpty()) {
			Record commit_record = new Record(txID, Record.COMMIT);
			lm.appendLogRecord(commit_record.serialize());
			writesets.remove(txID);
			return;
		}

		for(WritesetEntry x : writeset) {
			//tag is unused in this implementation:
			Record r = new Record(txID, x.key, x.value);
			int write_offset = lm.appendLogRecord(r.serialize());
			x.tag = (long) write_offset;
			//latestValues.put(x.key, new TaggedValue(tag, x.value));
		}

		Record commit_record = new Record(txID, Record.COMMIT);
		lm.appendLogRecord(commit_record.serialize());

		for (WritesetEntry x: writeset) {
			sm.queueWrite(x.key, x.tag, x.value);
			outstandingTags.add(x.tag);
			latestValues.put(x.key, new TaggedValue(x.tag, x.value));
		}

		writesets.remove(txID);
	}
	/**
	 * Aborts a transaction.
	 */
	public void abort(long txID) {
		writesets.remove(txID);
	}

	/**
	 * The storage manager will call back into this procedure every time a queued write becomes persistent.
	 * These calls are in order of writes to a key and will occur once for every such queued write, unless a crash occurs.
	 */
	public void writePersisted(long key, long persisted_tag, byte[] persisted_value) {
		// TODO: Implement log truncation logic
		outstandingTags.remove(persisted_tag);
		int new_trunc_point;
		if (outstandingTags.isEmpty()) {
			new_trunc_point = lm.getLogEndOffset();
		} else {
			long min_outstanding = outstandingTags.first();
			new_trunc_point = (int) min_outstanding;
		}

		int curr_trunc = lm.getLogTruncationOffset();
		if (new_trunc_point > curr_trunc) {
			lm.setLogTruncationOffset(new_trunc_point);
		}
	}
}
