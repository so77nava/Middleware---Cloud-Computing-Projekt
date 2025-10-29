package mw.path;

import java.util.Arrays;

public class MWPath {
	String[] path;
	int numberOfIDs;
	int numberOfCalls;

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
