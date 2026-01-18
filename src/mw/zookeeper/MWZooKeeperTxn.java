package mw.zookeeper;

import java.io.Serializable;


public class MWZooKeeperTxn implements Serializable {
    public MWZooKeeperOperation operation;
    public MWZooKeeperImpl.NodeData nodeData;
    public String path;
    public long txid;
    public long followerRequestId;

    public MWZooKeeperTxn(String path , MWZooKeeperOperation operation ,MWZooKeeperImpl.NodeData nodeData ,long txid){
        this.nodeData = nodeData;
        this.operation = operation;
        this.path = path;
        this.txid = txid;
        this.followerRequestId = -1;
    }

}
