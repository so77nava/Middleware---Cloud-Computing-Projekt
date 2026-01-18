package mw.zookeeper;

import java.io.Serializable;

public class MWZooKeeperRequestWrapper implements Serializable {
    public MWZooKeeperRequest request;
    public long requestId;

    public MWZooKeeperRequestWrapper(MWZooKeeperRequest request, long requestId) {
        this.request = request;
        this.requestId = requestId;
    }
}
