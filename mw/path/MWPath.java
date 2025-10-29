package mw.path;

import java.util.Arrays;

public class MWPath {
	public String[] path;
	public int numberOfIDs;
	public int numberOfCalls;

	public MWPath() {}

	public MWPath(String[] path, int numberOfIDs, int numberOfCalls) {
		this.path = path;
		this.numberOfIDs = numberOfIDs;
		this.numberOfCalls = numberOfCalls;
	}

	@Override
	public String toString() {
		return String.format("{'path': %s, 'numberOfIDs': %d, 'numberOfCalls': %d}", Arrays.toString(path), numberOfIDs, numberOfCalls);
	}
}
