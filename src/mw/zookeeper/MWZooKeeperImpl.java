package mw.zookeeper;

import java.time.Instant;
import java.util.HashMap;



public class MWZooKeeperImpl {

	public record NodeData(byte[] data , MWZooKeeperStat stats){

	}

	private final HashMap<String,NodeData> confirmedState = new HashMap<>();
	private final HashMap<String,MWZooKeeperTxn> actualState = new HashMap<>();

	public synchronized MWZooKeeperResponse processReadRequest(MWZooKeeperRequest request) {
		String path = request.getPath();
		NodeData nodeData = confirmedState.get(path);
		int confirmedVersion = nodeData.stats().getVersion();
		MWZooKeeperResponse response = new MWZooKeeperResponse();
		if(request.getVersion() != confirmedVersion){
			response.setException(new MWZooKeeperException("confirmed version " + confirmedVersion + " required version " +
					request.getVersion()));
			return response;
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
			default:
				System.err.println("Unknown write request " + request.getOperation());
		}
		return null;
	}

	private MWZooKeeperTxn handleCreate(MWZooKeeperRequest request , long zxid){
		if(confirmedState.containsKey(request.getPath()) || actualState.containsKey(request.getPath())){
			System.err.println("Path " + request.getPath() + " already exists");
			return null;
		}
		NodeData pathData = new NodeData(request.getData(),new MWZooKeeperStat(0, Instant.now().toEpochMilli(),zxid));
		MWZooKeeperTxn transaction =  new MWZooKeeperTxn(request.getPath(),request.getOperation(),pathData,zxid);
		actualState.put(request.getPath(),transaction);
		return transaction;
	}

	private MWZooKeeperTxn handleDelete(MWZooKeeperRequest request , long zxid ){
		if(!confirmedState.containsKey(request.getPath()) && !actualState.containsKey(request.getPath())){
			System.err.println("Path " + request.getPath() + " doesn't exists");
			return null;
		}
		return new MWZooKeeperTxn(request.getPath(),request.getOperation(),null,zxid);
	}

	private MWZooKeeperTxn handleOverwrite(MWZooKeeperRequest request , long zxid){
		int requestVersion = request.getVersion();
		if(!confirmedState.containsKey(request.getPath()) && !actualState.containsKey(request.getPath()) ){
			System.err.println("Path " + request.getPath() + " doesn't exists");
			return null;
		}
		if(actualState.containsKey(request.getPath()) && actualState.get(request.getPath()).nodeData.stats.getVersion() != requestVersion){
			return null;
		}
		if(!actualState.containsKey(request.getPath()) && confirmedState.get(request.getPath()).stats().getVersion() != requestVersion){
			return null;
		}
		NodeData pathData = new NodeData(request.getData(),new MWZooKeeperStat(requestVersion+1, Instant.now().toEpochMilli(),zxid));
		MWZooKeeperTxn transaction =  new MWZooKeeperTxn(request.getPath(),request.getOperation(),pathData,zxid);
		actualState.put(request.getPath(),transaction);
		return transaction;
	}

	public synchronized MWZooKeeperResponse applyTxn(MWZooKeeperTxn txn, long zxid) {
		MWZooKeeperResponse response = new MWZooKeeperResponse();
		response.setPath(txn.path);

		switch(txn.operation){
			case CREATE:
				if(confirmedState.containsKey(txn.path)){
					response.setException(new MWZooKeeperException("Path already exists"));
					return response;
				}
				confirmedState.put(txn.path, txn.nodeData);
				actualState.remove(txn.path);
				response.setData(txn.nodeData.data());
				response.setStat(txn.nodeData.stats());
				break;

			case DELETE:
				if(!confirmedState.containsKey(txn.path)){
					response.setException(new MWZooKeeperException("Path doesn't exist"));
					return response;
				}
				confirmedState.remove(txn.path);
				actualState.remove(txn.path);
				break;

			case SET_DATA:
				if(!confirmedState.containsKey(txn.path)){
					response.setException(new MWZooKeeperException("Path doesn't exist"));
					return response;
				}
				confirmedState.put(txn.path, txn.nodeData);
				actualState.remove(txn.path);
				response.setData(txn.nodeData.data());
				response.setStat(txn.nodeData.stats());
				break;

			default:
				response.setException(new MWZooKeeperException("Unknown operation: " + txn.operation));
		}

		return response;
	}

}
