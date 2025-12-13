package mw.namenode;

import java.util.Arrays;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.ConcurrentHashMap;

public class MWFileMetaData {
	public static class FileBlock {
		public ArrayList<String> servers = new ArrayList<>();
		public String id;

		@Override
		public String toString() {
			return "{" + id + ":" + String.join(", ", servers) + "}";
		}
	}

	public static class MWFile {
		public ArrayList<FileBlock> blocks = new ArrayList<>();
		public long filesize = 0;

		@Override
		public String toString() {
			String strBlocks = "";
			for (var b : blocks) {
				strBlocks += "{" + b + "} ";
			}
			return strBlocks +" " + filesize;//+ " " + lease.get();
		}
	}

	static class LeaseUnit {
		MWFile file = new MWFile();
		AtomicLong lease = new AtomicLong(0);

		@Override
		public String toString() {
			return file.toString() + " lease:" + lease;
		}
	}
	public ConcurrentHashMap<String, LeaseUnit> map = new ConcurrentHashMap<>();
	public AtomicLong idCounter = new AtomicLong(1);

}
