package mw.path;

public class MWPath {
    private String[] path;
    private int numberOfIds;
    private int numberOfCalls;

    // No-arg constructor required by some JSON-B implementations
    public MWPath() {
    }

    public MWPath(String[] path, int numberOfIds, int numberOfCalls){
        this.path = path;
        this.numberOfIds = numberOfIds;
        this.numberOfCalls = numberOfCalls;
    }

    public String[] getPath() {
        return path;
    }

    public int getNumberOfIds() {
        return numberOfIds;
    }

    public int getNumberOfCalls() {
        return numberOfCalls;
    }

    // Optional: setters in case deserialization is needed later
    public void setPath(String[] path) {
        this.path = path;
    }

    public void setNumberOfIds(int numberOfIds) {
        this.numberOfIds = numberOfIds;
    }

    public void setNumberOfCalls(int numberOfCalls) {
        this.numberOfCalls = numberOfCalls;
    }
}
