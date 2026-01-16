package mw.zookeeper;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.*;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;
import static java.lang.System.exit;

public class MWZooKeeperServer {
    private static final ExecutorService executor = Executors.newFixedThreadPool(Runtime.getRuntime().availableProcessors()*2);
    private static final MWZooKeeperImpl zookeeperService = new MWZooKeeperImpl();
    private static final AtomicLong txid = new AtomicLong(0);
    private static final Logger log = LoggerFactory.getLogger(MWZooKeeperServer.class);


    static void main(String[] args) throws IOException {
        if(args.length != 2){
            System.err.println("Usage: MWZooKeeperServer <port>");
            exit(1);
        }
        int port = Integer.parseInt(args[1]);
        ServerSocket socket = new ServerSocket(port);
        while(true){
            Socket client = socket.accept();
            executor.submit(new WorkerRunnable(client));
        }
    }



    static class WorkerRunnable implements Runnable {
        private final Socket client;
        public WorkerRunnable(Socket client) {
            this.client = client;
        }

        @Override
        public void run() {
            try (Socket socket = this.client) {
                socket.setTcpNoDelay(true);
                ObjectInputStream inputStream = new ObjectInputStream(socket.getInputStream());
                ObjectOutputStream outputStream = new ObjectOutputStream(socket.getOutputStream());
                while (!Thread.currentThread().isInterrupted()) {
                    MWZooKeeperRequest request = (MWZooKeeperRequest) inputStream.readObject();
                    switch(request.getOperation()){
                        case CREATE:
                        case DELETE:
                        case SET_DATA:
                            //TODO get id from zab with createZXID
                            MWZooKeeperTxn transaction =  zookeeperService.processWriteRequest(request,txid.getAndIncrement());
                            //TODO check transaction against null and forward transaction to zab for replication
                        case GET_DATA:
                            MWZooKeeperResponse response =  zookeeperService.processReadRequest(request);
                            outputStream.writeObject(response);
                            outputStream.flush();
                        default:
                            System.err.printf("Unrecognized request for: %s\n",request.toString());
                    }
                }
            } catch (Exception e) {
                log.error("e: ", e);
            }
        }
    }
}
