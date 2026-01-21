package mw.zookeeper;

import java.io.Serializable;


public class MWZooKeeperTxn implements Serializable {
    public MWZooKeeperOperation operation;
    public MWZooKeeperImpl.NodeData nodeData;
    public String path;
    public long txid;
    public long followerRequestId;
    public long requestVersion;
    public boolean isValid;
    public MWZooKeeperTxn(String path , MWZooKeeperOperation operation ,MWZooKeeperImpl.NodeData nodeData ,long txid,
                          long requestVersion, boolean isValid){
        this.nodeData = nodeData;
        this.operation = operation;
        this.path = path;
        this.txid = txid;
        this.followerRequestId = -1;
        this.requestVersion = requestVersion;
        this.isValid = isValid;
    }

}
