package mw.zookeeper;

import org.apache.zookeeper.zab.*;
import org.checkerframework.checker.nullness.qual.NonNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.*;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.*;

import static java.lang.System.exit;

public class MWZooKeeperServer {
    private static final MWZooKeeperImpl zookeeperService = new MWZooKeeperImpl();
    private static Zab zab;
    private static final Logger log = LoggerFactory.getLogger(MWZooKeeperServer.class);
    private static ZabStatus status;
    private static final ConcurrentHashMap<Long, CompletableFuture<MWZooKeeperResponse>> pendingTransactions = new ConcurrentHashMap<>();

    public static void main(String[] args) throws IOException, InterruptedException {
        if(args.length != 1){
            System.err.println("Usage: MWZooKeeperServer <port>");
            exit(1);
        }
        int port = Integer.parseInt(args[0]);
        ZabCallback zabCallback = new ZabCallBackImpl();

        Properties zabProperties = getZabProperties(port);

        zab = new MultiZab(zabProperties, zabCallback);
        zab.startup();
        try(ServerSocket socket = new ServerSocket(port)){
            while(true){
                Socket client = socket.accept();
                new Thread(() -> handleClient(client)).start();
            }
        }

    }

    private static @NonNull Properties getZabProperties(int port) throws IOException {
        Properties zabProperties = new Properties();
        zabProperties.setProperty("myid", String.valueOf(port));

        try (BufferedReader br = new BufferedReader(new FileReader("mw/zookeeper/replicas_address.txt"))) {
            String line;
            while ((line = br.readLine()) != null) {
                line = line.trim();
                if (!line.isEmpty()) {
                    String[] parts = line.split(":");
                    String host = parts[0];
                    int peerPort = Integer.parseInt(parts[1]);
                    if(peerPort == port){
                        host = "localhost";
                    }
                    int zabPort = peerPort + 3;
                    zabProperties.setProperty("peer" + peerPort, host + ":" + zabPort);
                }
            }
        }
        return zabProperties;
    }

    private static void handleForwardedRequest(MWZooKeeperRequest request){
        long followerRequestId = request.requestId;

        log.info("[LEADER] Received forwarded request from follower - Operation: {}, Path: {}, RequestID: {}",
                request.getOperation(), request.getPath(), followerRequestId);

        switch(request.getOperation()){
            case CREATE:
            case DELETE:
            case SET_DATA:
            case DELETE_EPHEMERAL:
                long zxid = zab.createZXID();
                log.info("[LEADER] Created ZXID {} for forwarded request - Operation: {}, Path: {}",
                        zxid, request.getOperation(), request.getPath());
                MWZooKeeperTxn transaction = zookeeperService.processWriteRequest(request, zxid);
                if(transaction != null) {
                    transaction.followerRequestId = followerRequestId;
                    CompletableFuture<MWZooKeeperResponse> future = new CompletableFuture<>();
                    pendingTransactions.put(followerRequestId, future);
                    log.info("[LEADER] Proposing transaction with ZXID {} for follower RequestID {}",
                            zxid, followerRequestId);
                    zab.proposeTxn(transaction, zxid);
                } else {
                    log.error("[LEADER] Failed to create transaction for forwarded request - Path: {}", request.getPath());
                }
                break;
            default:
                log.error("[LEADER] Unrecognized operation for forwarded request: {}", request.getOperation());
        }
    }

    private static void handleClient(Socket client) {
        UUID clientId = UUID.randomUUID();
        try (Socket socket = client) {
            socket.setTcpNoDelay(true);
            ObjectInputStream inputStream = new ObjectInputStream(socket.getInputStream());
            ObjectOutputStream outputStream = new ObjectOutputStream(socket.getOutputStream());
            log.info("Client connected from {}", socket.getRemoteSocketAddress());
            while (!Thread.currentThread().isInterrupted()) {
                MWZooKeeperRequest request = (MWZooKeeperRequest) inputStream.readObject();
                request.setEphemeralId(clientId);
                log.info("[{}] Received client request - Operation: {}, Path: {}",
                        status, request.getOperation(), request.getPath());

                switch(request.getOperation()){
                    case CREATE:
                    case DELETE:
                    case SET_DATA:
                        long zxid;
                        MWZooKeeperTxn transaction;
                        MWZooKeeperResponse writeResponse = null;
                        CompletableFuture<MWZooKeeperResponse> future = new CompletableFuture<>();
                        if(status == ZabStatus.LEADING){
                            log.info("[LEADER] Processing write request locally - Operation: {}, Path: {}",
                                    request.getOperation(), request.getPath());
                            zxid = zab.createZXID();
                            log.info("[LEADER] Created ZXID {} for Operation: {}, Path: {}",
                                    zxid, request.getOperation(), request.getPath());
                            transaction = zookeeperService.processWriteRequest(request, zxid);
                            pendingTransactions.put(zxid, future);
                            log.info("[LEADER] Proposing transaction with ZXID {} to cluster", zxid);
                            zab.proposeTxn(transaction, zxid);
                        } else {
                            log.info("[FOLLOWER] Forwarding write request to leader - Operation: {}, Path: {}",
                                    request.getOperation(), request.getPath());
                            long requestId = System.nanoTime();
                            pendingTransactions.put(requestId, future);
                            request.requestId = requestId;
                            log.info("[FOLLOWER] Forwarding request with RequestID {} for Path: {}",
                                    requestId, request.getPath());
                            zab.forwardRequest(request);
                        }

                        log.info("[{}] Waiting for write response - Operation: {}, Path: {}",
                                status, request.getOperation(), request.getPath());
                        try{
                            writeResponse = future.get(60, TimeUnit.SECONDS);
                            boolean success;
                            try {
                                writeResponse.getPath();
                                success = true;
                            } catch (MWZooKeeperException e) {
                                success = false;
                            }
                            log.info("[{}] Received write response - Operation: {}, Path: {}, Success: {}",
                                    status, request.getOperation(), request.getPath(), success);
                        }catch(TimeoutException ignored){
                            log.error("[{}] Write request timeout - Operation: {}, Path: {}",
                                    status, request.getOperation(), request.getPath());
                        }

                        if(writeResponse != null){
                            outputStream.writeObject(writeResponse);
                        }else{
                            writeResponse = new MWZooKeeperResponse();
                            writeResponse.setException(new MWZooKeeperException("Operation " + request.getOperation() + " timed out"));
                            outputStream.writeObject(writeResponse);
                        }
                        log.error("[{}] Sent timeout error to client - Operation: {}, Path: {}",
                                status, request.getOperation(), request.getPath());
                        outputStream.flush();
                        break;
                    case GET_DATA:
                        log.info("[{}] Processing read request - Path: {}", status, request.getPath());
                        MWZooKeeperResponse response = zookeeperService.processReadRequest(request);
                        boolean readSuccess;
                        try {
                            response.getData();
                            readSuccess = true;
                        } catch (MWZooKeeperException e) {
                            readSuccess = false;
                        }
                        log.info("[{}] Read request completed - Path: {}, Success: {}",
                                status, request.getPath(), readSuccess);
                        outputStream.writeObject(response);
                        outputStream.flush();
                        log.info("[{}] Sent read response to client - Path: {}", status, request.getPath());
                        break;
                    default:
                        log.error("[{}] Unrecognized operation: {} for Path: {}",
                                status, request.getOperation(), request.getPath());
                }
            }
        }catch(EOFException e){
            log.info("{} disconnected", client.getInetAddress().getHostName());
            triggerEphemeralCleanup(clientId);
        }
        catch (Exception e) {
            log.error("Error handling client connection: ", e);
        }
    }

    private static void setStatus(ZabStatus status){
        log.info("Status changed to: {}", status);
        MWZooKeeperServer.status = status;
    }

    private static void executeTransaction(MWZooKeeperTxn transaction, long zxid){
        log.info("[{}] Executing transaction with ZXID {} - Operation: {}, Path: {}",
                status, zxid, transaction.operation, transaction.path);

        MWZooKeeperResponse response = zookeeperService.applyTxn(transaction, zxid);

        long pendingId = transaction.followerRequestId != -1 ? transaction.followerRequestId : zxid;
        boolean success;
        try {
            response.getPath();
            success = true;
        } catch (MWZooKeeperException e) {
            success = false;
        }
        log.info("[{}] Transaction executed with ZXID {} - PendingID: {}, Success: {}",
                status, zxid, pendingId, success);

        CompletableFuture<MWZooKeeperResponse> future = pendingTransactions.remove(pendingId);
        if(future != null) {
            future.complete(response);
            log.info("[{}] Completed pending future for ID {} (ZXID: {})", status, pendingId, zxid);
        } else {
            log.debug("[{}] No pending future found for ID {} (ZXID: {})", status, pendingId, zxid);
        }
    }

    private static void triggerEphemeralCleanup(UUID clientId){
        long zxid;
        MWZooKeeperTxn transaction;
        CompletableFuture<MWZooKeeperResponse> future = new CompletableFuture<>();
        MWZooKeeperRequest request = new MWZooKeeperRequest(MWZooKeeperOperation.DELETE_EPHEMERAL, clientId.toString());
        request.setEphemeralId(clientId);
        request.setEphemeral(true);
        request.setVersion(-1);
        request.setData(null);
        if(status == ZabStatus.LEADING){
            log.info("[LEADER] Processing ephemeral cleanup for node {}",clientId);
            zxid = zab.createZXID();
            log.info("[LEADER] Created ZXID for ephemeral cleanup for node: {}",clientId);
            transaction = zookeeperService.processWriteRequest(request, zxid);
            pendingTransactions.put(zxid, future);
            log.info("[LEADER] Proposing transaction with ZXID {} to cluster", zxid);
            zab.proposeTxn(transaction, zxid);
        } else {
            log.info("[FOLLOWER] Forwarding ephemeral cleanup request for node {} to leader",clientId);
            long requestId = System.nanoTime();
            pendingTransactions.put(requestId, future);
            request.requestId = requestId;
            zab.forwardRequest(request);
        }

        log.info("[{}] Waiting for ephemeral cleanup response for node {}",
                status,clientId);
        try{
            future.get(60, TimeUnit.SECONDS);
            log.info("[{}] Received response for ephemeral cleanup for node {}",
                    status, clientId);
        }catch(TimeoutException | InterruptedException | ExecutionException ignored){
            log.error("[{}] Response for ephemeral cleanup for node {} timed out",
                    status, clientId);
        }
    }

    private static class ZabCallBackImpl implements ZabCallback {

        @Override
        public void deliverTxn(Serializable serializable, long l) {
            MWZooKeeperTxn transaction = (MWZooKeeperTxn) serializable;
            log.info("[{}] Delivering transaction with ZXID {} - Operation: {}, Path: {}",
                    status, l, transaction.operation, transaction.path);
            executeTransaction(transaction, l);
        }

        @Override
        public void deliverRequest(Serializable serializable) {
            MWZooKeeperRequest request = (MWZooKeeperRequest) serializable;
            log.info("[{}] Delivering forwarded request - RequestID: {}, Operation: {}, Path: {}",
                    status, request.requestId, request.getOperation(), request.getPath());
            handleForwardedRequest(request);
        }

        @Override
        public void status(ZabStatus zabStatus, String s) {
            log.info("Zab status update: {} - {}", zabStatus, s);
            setStatus(zabStatus);
        }
    }
}
