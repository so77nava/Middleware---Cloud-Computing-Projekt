package mw.zookeeper;

import org.apache.zookeeper.zab.MultiZab;
import org.apache.zookeeper.zab.Zab;
import org.apache.zookeeper.zab.ZabCallback;
import org.apache.zookeeper.zab.ZabStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.*;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static java.lang.System.exit;

public class MWZooKeeperServer {
    private static final MWZooKeeperImpl zookeeperService = new MWZooKeeperImpl();
    private static Zab zab;
    private static final Logger log = LoggerFactory.getLogger(MWZooKeeperServer.class);
    private static ZabStatus status;
    private static final ConcurrentHashMap<Long, CompletableFuture<MWZooKeeperResponse>> pendingTransactions = new ConcurrentHashMap<>();

    public static void main(String[] args) throws IOException, InterruptedException {
        if(args.length != 2){
            System.err.println("Usage: MWZooKeeperServer <port>");
            exit(1);
        }
        int port = Integer.parseInt(args[1]);
        ZabCallback zabCallback = new ZabCallBackImpl();
        //TODO initialize zab properties and multi node
        zab.startup();
        try(ServerSocket socket = new ServerSocket(port)){
            while(true){
                Socket client = socket.accept();
                new Thread(() -> handleClient(client)).start();
            }
        }

    }

    private static void handleForwardedRequest(MWZooKeeperRequestWrapper wrapper){
        MWZooKeeperRequest request = wrapper.request;
        long followerRequestId = wrapper.requestId;

        switch(request.getOperation()){
            case CREATE:
            case DELETE:
            case SET_DATA:
                long zxid = zab.createZXID();
                MWZooKeeperTxn transaction = zookeeperService.processWriteRequest(request, zxid);
                if(transaction != null) {
                    transaction.followerRequestId = followerRequestId;
                    zab.proposeTxn(transaction, zxid);
                }
                break;
            default:
                System.err.printf("Unrecognized request for: %s\n",request);
        }
    }

    private static void handleClient(Socket client) {
        try (Socket socket = client) {
            socket.setTcpNoDelay(true);
            ObjectInputStream inputStream = new ObjectInputStream(socket.getInputStream());
            ObjectOutputStream outputStream = new ObjectOutputStream(socket.getOutputStream());
            while (!Thread.currentThread().isInterrupted()) {
                MWZooKeeperRequest request = (MWZooKeeperRequest) inputStream.readObject();
                switch(request.getOperation()){
                    case CREATE:
                    case DELETE:
                    case SET_DATA:
                        long zxid;
                        MWZooKeeperTxn transaction;
                        MWZooKeeperResponse writeResponse = null;
                        CompletableFuture<MWZooKeeperResponse> future = new CompletableFuture<>();
                        if(status == ZabStatus.LEADING){
                            zxid = zab.createZXID();
                            transaction = zookeeperService.processWriteRequest(request, zxid);
                            if(transaction != null) {
                                pendingTransactions.put(zxid, future);
                                zab.proposeTxn(transaction, zxid);
                            } else {
                                MWZooKeeperResponse errorResponse = new MWZooKeeperResponse();
                                errorResponse.setException(new MWZooKeeperException("Transaction creation failed"));
                                outputStream.writeObject(errorResponse);
                                outputStream.flush();
                                continue;
                            }
                        } else {
                            long requestId = System.nanoTime();
                            pendingTransactions.put(requestId, future);
                            MWZooKeeperRequestWrapper wrapper = new MWZooKeeperRequestWrapper(request, requestId);
                            zab.forwardRequest(wrapper);
                        }
                        try{
                            writeResponse = future.get(60, TimeUnit.SECONDS);
                        }catch(TimeoutException ignored){

                        }
                        if(writeResponse != null){
                            outputStream.writeObject(writeResponse);
                        }else{
                            writeResponse = new MWZooKeeperResponse();
                            writeResponse.setException(new MWZooKeeperException("Operation " + request.getOperation() + " timed out"));
                            outputStream.writeObject(writeResponse);
                        }
                        outputStream.flush();
                        break;
                    case GET_DATA:
                        MWZooKeeperResponse response = zookeeperService.processReadRequest(request);
                        outputStream.writeObject(response);
                        outputStream.flush();
                        break;
                    default:
                        System.err.printf("Unrecognized request for: %s\n",request);
                }
            }
        } catch (Exception e) {
            log.error("e: ", e);
        }
    }

    private static void setStatus(ZabStatus status){
        MWZooKeeperServer.status = status;
    }

    private static void executeTransaction(MWZooKeeperTxn transaction, long zxid){
        MWZooKeeperResponse response = zookeeperService.applyTxn(transaction, zxid);

        long pendingId = transaction.followerRequestId != -1 ? transaction.followerRequestId : zxid;
        CompletableFuture<MWZooKeeperResponse> future = pendingTransactions.remove(pendingId);
        if(future != null) {
            future.complete(response);
        }
    }

    private static class ZabCallBackImpl implements ZabCallback {

        @Override
        public void deliverTxn(Serializable serializable, long l) {
            MWZooKeeperTxn transaction = (MWZooKeeperTxn) serializable;
            executeTransaction(transaction, l);
        }

        @Override
        public void deliverRequest(Serializable serializable) {
            MWZooKeeperRequestWrapper wrapper = (MWZooKeeperRequestWrapper) serializable;
            handleForwardedRequest(wrapper);
        }

        @Override
        public void status(ZabStatus zabStatus, String s) {
            setStatus(zabStatus);
        }
    }
}
