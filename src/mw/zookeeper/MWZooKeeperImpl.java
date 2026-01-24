package mw.zookeeper;

import java.io.Serializable;
import java.time.Instant;
import java.util.*;


public class MWZooKeeperImpl {

	public record NodeData(byte[] data , MWZooKeeperStat stats, boolean ephemeral, UUID clientId) implements Serializable {

	}

	private final HashMap<String,NodeData> confirmedState = new HashMap<>();
	private final HashMap<String,List<MWZooKeeperTxn>> actualState = new HashMap<>();

	public synchronized MWZooKeeperResponse processReadRequest(MWZooKeeperRequest request) {
		String path = request.getPath();
		NodeData nodeData = confirmedState.get(path);
		MWZooKeeperResponse response = new MWZooKeeperResponse();
		if(nodeData == null){
			response.setException(new MWZooKeeperException("Path " + request.getPath() + " doesn't exists" +
					request.getVersion()));
			return response;
		}
		if(ongoingEphemeralCleanup(request)){ //TODO For read operations too ??
			System.err.println("Ongoing ephemeral cleanup for  " + request.getPath());
			response.setException(new MWZooKeeperException("Path " + request.getPath() + " doesn't exists" +
					request.getVersion()));
			return response;
		}
		int confirmedVersion = nodeData.stats().getVersion();
		if(request.getVersion() != -1){
			if(request.getVersion() != confirmedVersion){
				response.setException(new MWZooKeeperException("confirmed version " + confirmedVersion + " required version " +
						request.getVersion()));
				return response;
			}
		}
		response.setData(nodeData.data());
		response.setStat(nodeData.stats());
		response.setPath(request.getPath());
		return response;
	}

	public synchronized MWZooKeeperTxn processWriteRequest(MWZooKeeperRequest request, long zxid) {
		switch(request.getOperation()){
			case CREATE:
				return handleCreate(request,zxid);
			case DELETE:
				return handleDelete(request,zxid);
			case SET_DATA:
				return handleOverwrite(request,zxid);
			case DELETE_EPHEMERAL:
				return handleDeleteEphemeral(request,zxid);
			default:
				System.err.println("Unknown write request " + request.getOperation());
		}
		return null;
	}

	private MWZooKeeperTxn handleDeleteEphemeral(MWZooKeeperRequest request, long zxid) {
		return getTxn(request,zxid);
	}

	private MWZooKeeperTxn handleCreate(MWZooKeeperRequest request , long zxid){
		if(confirmedState.containsKey(request.getPath()) || actualState.containsKey(request.getPath())){
			System.err.println("Path " + request.getPath() + " already exists");
			NodeData pathData = new NodeData(request.getData(),new MWZooKeeperStat(0,
					Instant.now().toEpochMilli(),zxid),false,null
			);
			return new MWZooKeeperTxn(request.getPath(),request.getOperation(),pathData,zxid,0,false);
		}
		if(request.getEphemeral() && !isValidEphemeralRequest(request)){
			System.err.println("Ephemeral path " + request.getPath() + " should be a leaf node");
			NodeData pathData = new NodeData(request.getData(),new MWZooKeeperStat(0,
					Instant.now().toEpochMilli(),zxid),false,null);
			return new MWZooKeeperTxn(request.getPath(),request.getOperation(),pathData,zxid,0,false);
		}
		if(ongoingEphemeralCleanup(request)){
			System.err.println("Ongoing ephemeral cleanup for  " + request.getPath());
			NodeData pathData = new NodeData(request.getData(),new MWZooKeeperStat(0,
					Instant.now().toEpochMilli(),zxid),false,null);
			return new MWZooKeeperTxn(request.getPath(),request.getOperation(),pathData,zxid,0,false);
		}

		if(parentIsEphemeralNode(request)){
			System.err.println("Ephemeral node should be a leaf for " + request.getPath());
			NodeData pathData = new NodeData(request.getData(),new MWZooKeeperStat(0,
					Instant.now().toEpochMilli(),zxid),false,null);
			return new MWZooKeeperTxn(request.getPath(),request.getOperation(),pathData,zxid,0,false);
		}
		NodeData pathData = new NodeData(request.getData(),new MWZooKeeperStat(0,
				Instant.now().toEpochMilli(),zxid),request.getEphemeral(),request.getEphemeralId());
		MWZooKeeperTxn transaction =  new MWZooKeeperTxn(request.getPath(),request.getOperation(),pathData,zxid,0,true);
		List<MWZooKeeperTxn> txnList = new ArrayList<>();
		txnList.add(transaction);
		actualState.put(request.getPath(),txnList);
		return transaction;
	}
	private boolean ongoingEphemeralCleanup(MWZooKeeperRequest request){
		List<MWZooKeeperTxn> txnList = actualState.get(request.getPath());
		return txnList != null && !txnList.isEmpty() && txnList.get(txnList.size()-1).operation == MWZooKeeperOperation.DELETE_EPHEMERAL;
    }

	private MWZooKeeperTxn handleDelete(MWZooKeeperRequest request , long zxid ){
		if(!confirmedState.containsKey(request.getPath()) && !actualState.containsKey(request.getPath())){
			System.err.println("Path " + request.getPath() + " doesn't exists");
			NodeData pathData = new NodeData(request.getData(),new MWZooKeeperStat(0,
					Instant.now().toEpochMilli(),zxid),false,null);
			return new MWZooKeeperTxn(request.getPath(),request.getOperation(),pathData,zxid,request.getVersion(),false);
		}
		if(!isCorrectVersion(request)){
			NodeData pathData = new NodeData(request.getData(),new MWZooKeeperStat(0,
					Instant.now().toEpochMilli(),zxid),false,null);
			return new MWZooKeeperTxn(request.getPath(),request.getOperation(),pathData,zxid,request.getVersion(),false);
		}
		if(ongoingEphemeralCleanup(request)){
			System.err.println("Ongoing ephemeral cleanup for  " + request.getPath());
			NodeData pathData = new NodeData(request.getData(),new MWZooKeeperStat(0,
					Instant.now().toEpochMilli(),zxid),false,null);
			return new MWZooKeeperTxn(request.getPath(),request.getOperation(),pathData,zxid,0,false);
		}
		return getTxn(request,zxid);
	}

	private MWZooKeeperTxn handleOverwrite(MWZooKeeperRequest request , long zxid){
		if(!confirmedState.containsKey(request.getPath()) ){
			System.err.println("Path " + request.getPath() + " doesn't exists");
			NodeData pathData = new NodeData(request.getData(),new MWZooKeeperStat(0,
					Instant.now().toEpochMilli(),zxid),false,null);
			return new MWZooKeeperTxn(request.getPath(),request.getOperation(),pathData,zxid,request.getVersion(),false);
		}
		if(!isCorrectVersion(request)){
			NodeData pathData = new NodeData(request.getData(),new MWZooKeeperStat(0,
					Instant.now().toEpochMilli(),zxid),false,null);
			return new MWZooKeeperTxn(request.getPath(),request.getOperation(),pathData,zxid,request.getVersion(),false);
		}
		if(ongoingEphemeralCleanup(request)){
			System.err.println("Ongoing ephemeral cleanup for  " + request.getPath());
			NodeData pathData = new NodeData(request.getData(),new MWZooKeeperStat(0,
					Instant.now().toEpochMilli(),zxid),false,null);
			return new MWZooKeeperTxn(request.getPath(),request.getOperation(),pathData,zxid,0,false);
		}
		return getTxn(request,zxid);
	}

	public synchronized MWZooKeeperResponse applyTxn(MWZooKeeperTxn txn, long zxid) {
		MWZooKeeperResponse response = new MWZooKeeperResponse();
		if(!txn.isValid){
			response.setException(new MWZooKeeperException("transaction can't be applied"));
			return response;
		}
		response.setPath(txn.path);
		switch(txn.operation){
			case CREATE:
				if(confirmedState.containsKey(txn.path)){
					response.setException(new MWZooKeeperException("Path already exists"));
					removeTxnFromActualState(txn);
					return response;
				}
				confirmedState.put(txn.path, txn.nodeData);
				removeTxnFromActualState(txn);
				response.setData(txn.nodeData.data());
				response.setStat(txn.nodeData.stats());
				break;

			case DELETE:
				if(!confirmedState.containsKey(txn.path)){
					response.setException(new MWZooKeeperException("Path doesn't exist"));
					removeTxnFromActualState(txn);
					return response;
				}
				if(txn.requestVersion != -1 && confirmedState.get(txn.path).stats().getVersion() != txn.requestVersion){
					response.setException(new MWZooKeeperException("Path doesn't exist"));
					removeTxnFromActualState(txn);
					return response;
				}
				confirmedState.remove(txn.path);
				removeTxnFromActualState(txn);
				break;

			case DELETE_EPHEMERAL:
				UUID clientId = txn.nodeData.clientId;
				List<String> keysToRemove = new ArrayList<>();
				for(String kv : confirmedState.keySet()){
					NodeData nodeData = confirmedState.get(kv);
					if(nodeData.clientId() != null && nodeData.clientId().equals(clientId) && nodeData.ephemeral()){
						keysToRemove.add(kv);
					}
				}
				for(String key : keysToRemove){
					confirmedState.remove(key);
				}
				removeTxnFromActualState(txn);
				break;
			case SET_DATA:
				if(!confirmedState.containsKey(txn.path)){
					response.setException(new MWZooKeeperException("Path doesn't exist"));
					removeTxnFromActualState(txn);
					return response;
				}
				if(txn.requestVersion != -1 && confirmedState.get(txn.path).stats().getVersion() != txn.requestVersion){
					response.setException(new MWZooKeeperException("Path doesn't exist"));
					removeTxnFromActualState(txn);
					return response;
				}

				confirmedState.put(txn.path, txn.nodeData);
				removeTxnFromActualState(txn);
				response.setData(txn.nodeData.data());
				response.setStat(txn.nodeData.stats());
				break;

			default:
				response.setException(new MWZooKeeperException("Unknown operation: " + txn.operation));
		}

		return response;
	}

	private void removeTxnFromActualState(MWZooKeeperTxn txn){
		List<MWZooKeeperTxn> txnList = actualState.get(txn.path);
		if(txnList != null){
            txnList.removeIf(tx -> txn.txid == tx.txid);
			if(txnList.isEmpty()){
				actualState.remove(txn.path);
			}
		}
	}

	private boolean isCorrectVersion(MWZooKeeperRequest request){
		int requestVersion = request.getVersion();
		if(requestVersion != -1){
			if(actualState.containsKey(request.getPath()) && actualState.get(request.getPath()).get(0).nodeData.stats.getVersion() != requestVersion){
				return false;
			}
            return actualState.containsKey(request.getPath()) || confirmedState.get(request.getPath()).stats().getVersion() == requestVersion;
		}
		return true;
	}

	private MWZooKeeperTxn getTxn(MWZooKeeperRequest request ,  long zxid){
		long requestVersion = request.getVersion();
		int nextVersion;
		boolean isEphemeral;
		if(request.getOperation() == MWZooKeeperOperation.DELETE_EPHEMERAL){
			NodeData pathData = new NodeData(request.getData(),new MWZooKeeperStat(0,
					Instant.now().toEpochMilli(),zxid),request.getEphemeral(),request.getEphemeralId());
			MWZooKeeperTxn transaction = new MWZooKeeperTxn(request.getPath(),request.getOperation(),pathData,zxid,requestVersion,true);
			actualState.put(request.getPath(),new ArrayList<>(){{add(transaction);}});
			return transaction;
		}
		if(actualState.containsKey(request.getPath())){
			nextVersion = actualState.get(request.getPath()).get(0).nodeData.stats.getVersion();
			isEphemeral = actualState.get(request.getPath()).get(0).nodeData.ephemeral();

		} else {
			nextVersion = confirmedState.get(request.getPath()).stats().getVersion() + 1;
			isEphemeral = confirmedState.get(request.getPath()).ephemeral();
			List<MWZooKeeperTxn> txnList = new ArrayList<>();
			actualState.put(request.getPath(), txnList);
		}
		NodeData pathData = new NodeData(request.getData(),new MWZooKeeperStat(nextVersion,
				Instant.now().toEpochMilli(),zxid),isEphemeral,request.getEphemeralId());
		MWZooKeeperTxn transaction = new MWZooKeeperTxn(request.getPath(),request.getOperation(),pathData,zxid,requestVersion,true);
		actualState.get(request.getPath()).add(transaction);
		return transaction;
	}

	private boolean isValidEphemeralRequest(MWZooKeeperRequest request){
		return !request.getPath().endsWith("/");
	}

	private boolean parentIsEphemeralNode(MWZooKeeperRequest request){
		int lastPath = request.getPath().lastIndexOf("/");
		if(lastPath == -1 || lastPath == 0){
			return false;
		}
		String parent =  request.getPath().substring(0, lastPath);
		NodeData confirmedNode = confirmedState.get(parent);
		if(confirmedNode != null && confirmedNode.ephemeral()){
			return true;
		}
		List<MWZooKeeperTxn> pendingTxns = actualState.get(parent);
		if(pendingTxns != null && !pendingTxns.isEmpty()){
			for(MWZooKeeperTxn txn : pendingTxns){
				if(txn.nodeData.ephemeral() && txn.operation == MWZooKeeperOperation.CREATE){
					return true;
				}
			}
		}
		return false;
	}
}
