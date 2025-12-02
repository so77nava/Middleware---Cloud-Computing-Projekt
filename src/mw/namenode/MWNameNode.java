package mw.namenode;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import javax.ws.rs.DELETE;
import javax.ws.rs.GET;
import javax.ws.rs.POST;
import javax.ws.rs.Path;
import javax.ws.rs.PathParam;
import javax.ws.rs.Produces;
import javax.ws.rs.QueryParam;
import javax.ws.rs.core.MediaType;
import javax.ws.rs.core.Response;

import org.glassfish.grizzly.http.server.HttpServer;
import org.glassfish.jersey.grizzly2.httpserver.GrizzlyHttpServerFactory;
import org.glassfish.jersey.server.ResourceConfig;


@Path("/namenode")
public class MWNameNode {

    private static final Map<String, MWFileMetaData> files = new ConcurrentHashMap<>();
    private static final long LEASE_DURATION_MS = 60_000L;

    private static final List<DatanodeInfo> datanodes = new ArrayList<>();
    private static final AtomicInteger nextDatanodeIndex = new AtomicInteger(0);

    private static final String JOURNAL_FILE = "namenode.journal";
    private static final Object JOURNAL_LOCK = new Object();

    



    /*static {
        MWFileMetaData example = new MWFileMetaData("example.txt", 1234L);
        example.addBlock(new MWBlockLocation("block-001", "localhost", 61000));
        files.put(example.getFileName(), example);
    }*/

    @GET
    @Produces(MediaType.APPLICATION_JSON)
    public Map<String, Long> listFiles() {

        Map<String, Long> result = new HashMap<>();

        for (MWFileMetaData meta : files.values()) {
            result.put(meta.getFileName(), meta.getFileSize());
        }

        return result;
    }

    @GET
    @Path("/{filename}")
    @Produces(MediaType.APPLICATION_JSON)
    public Response getFileMetaData(@PathParam("filename") String filename) {

        MWFileMetaData meta = files.get(filename);

        if (meta == null) {
            return Response.status(
                Response.Status.NOT_FOUND
            ).build();
        }

        return Response.ok(meta).build();
    }

    @POST
    @Path("/{filename}/lock")
    @Produces(MediaType.TEXT_PLAIN)
    public Response lockFile(
            @PathParam("filename") String filename,
            @QueryParam("lease") String leaseParam) {
        MWFileMetaData meta = files.get(filename);
        if (meta == null) {
            meta = new MWFileMetaData(filename, 0L);
            files.put(filename, meta);
        }

        synchronized (meta) {
            if (meta.hasValidLease()) {
                if (leaseParam != null && meta.isLeaseValid(leaseParam)) {
                    meta.renewLease(LEASE_DURATION_MS);
                    try {
                        persistFileMeta(meta);
                    } catch (IOException e) {
                        e.printStackTrace();
                        return Response.status(Response.Status.INTERNAL_SERVER_ERROR)
                            .entity("Die Verlängerung des Lease konnte nicht fortgesetzt werden.\n")
                            .type(MediaType.TEXT_PLAIN)
                            .build();
                    }
                    return Response.ok(meta.getLeaseId()).build();
                }

                return Response.status(Response.Status.CONFLICT)
                        .entity("Datei schon locked von einem anderen Client\n")
                        .type(MediaType.TEXT_PLAIN)
                        .build();
            }

            String newLeaseId = meta.acquireLease(LEASE_DURATION_MS);
            try {
                persistFileMeta(meta);
            } catch (IOException e) {
                e.printStackTrace();
                return Response.status(Response.Status.INTERNAL_SERVER_ERROR)
                        .entity("Die Verlängerung des Lease konnte nicht persistiert werden.\n")
                        .type(MediaType.TEXT_PLAIN)
                        .build();
            }
            return Response.ok(newLeaseId).build();
        }
    }

    @POST
    @Path("/{filename}/unlock")
    @Produces(MediaType.TEXT_PLAIN)
    public Response unlockFile(
            @PathParam("filename") String filename,
            @QueryParam("lease") String leaseParam) {

        MWFileMetaData meta = files.get(filename);

        if (meta == null) {
            return Response.status(Response.Status.NOT_FOUND)
                    .entity("Datei nicht gefunden.\n")
                    .type(MediaType.TEXT_PLAIN)
                    .build();
        }

        synchronized (meta) {
            if (leaseParam != null && meta.isLeaseValid(leaseParam)) {
                meta.clearLease();
                try {
                    persistFileMeta(meta);
                } catch (IOException e) {
                    e.printStackTrace();
                    return Response.status(Response.Status.INTERNAL_SERVER_ERROR)
                            .entity("Die Entsperrung konnte nicht aufrechterhalten werden.\n")
                            .type(MediaType.TEXT_PLAIN)
                            .build();
                }
                return Response.ok("Lease freigegeben.\n").build();
            } else {
                return Response.status(Response.Status.CONFLICT)
                        .entity("Ungültiger oder abgelaufener Lease.\n")
                        .type(MediaType.TEXT_PLAIN)
                        .build();
            }
        }
    }

    @POST
    @Path("/{filename}/alloc")
    @Produces(MediaType.APPLICATION_JSON)
    public Response allocateBlock(@PathParam("filename") String filename) {

        DatanodeInfo dataNode = chooseDatanode();
        if (dataNode == null) {
            return Response.status(Response.Status.INTERNAL_SERVER_ERROR)
                    .entity("Keine Datanodes in Namenode konfiguriert.\n")
                    .type(MediaType.TEXT_PLAIN)
                    .build();
        }
        String blockId = "blk-" + java.util.UUID.randomUUID().toString();

        MWBlockLocation location = new MWBlockLocation(
                blockId,
                dataNode.getHost(),
                dataNode.getPort()
        );

        return Response.ok(location).build();
    }

    @POST
    @Path("/{filename}/commit")
    @Produces(MediaType.APPLICATION_JSON)
    public Response commitFile(
            @PathParam("filename") String filename,
            @QueryParam("lease") String leaseParam,
            @QueryParam("size") Long newSize,
            @QueryParam("blockId") String blockId,
            @QueryParam("host") String host,
            @QueryParam("port") Integer port) {

        MWFileMetaData meta = files.get(filename);
        if (meta == null) {
            return Response.status(Response.Status.NOT_FOUND)
                    .entity("Datei nicht gefunden.\n")
                    .type(MediaType.TEXT_PLAIN)
                    .build();
        }

        synchronized (meta) {
            if (leaseParam == null || !meta.isLeaseValid(leaseParam)) {
                return Response.status(Response.Status.CONFLICT)
                        .entity("Ungültiger oder abgelaufener Lease.\n")
                        .type(MediaType.TEXT_PLAIN)
                        .build();
            }

            if (newSize != null) {
                if (newSize > meta.getFileSize()) {
                    meta.setFileSize(newSize);
                }
            }

            boolean hasBlockParams = (blockId != null && !blockId.isEmpty()) || host != null || port != null;                 

            if (hasBlockParams) {
                if (blockId == null || blockId.isEmpty() || host == null || host.isEmpty() || port == null) {                      
                    return Response.status(Response.Status.BAD_REQUEST)
                            .entity("Fehlende Block-Parameter (blockId, host, port).\n")
                            .type(MediaType.TEXT_PLAIN)
                            .build();
                }

                MWBlockLocation blockLocation = new MWBlockLocation(blockId, host, port);
                meta.addBlock(blockLocation);
            }

            try {
                persistFileMeta(meta);
            } catch (IOException e) {
                e.printStackTrace();
                return Response.status(Response.Status.INTERNAL_SERVER_ERROR)
                        .entity("Der Commit konnte nicht persistiert werden.\n")
                        .type(MediaType.TEXT_PLAIN)
                        .build();
            }

            return Response.ok(meta).build();
        }
    }

    @DELETE
    @Path("/{filename}")
    @Produces(MediaType.TEXT_PLAIN)
    public Response deleteFile(@PathParam("filename") String filename) {

        MWFileMetaData meta = files.get(filename);
        if (meta == null) {
            return Response.status(Response.Status.NOT_FOUND)
                    .entity("Datei nicht gefunden.\n")
                    .type(MediaType.TEXT_PLAIN)
                    .build();
        }

        synchronized (meta) {
            if (meta.hasValidLease()) {
                return Response.status(Response.Status.CONFLICT)
                        .entity("Die Datei ist derzeit durch eine Lease gesperrt; Löschen nicht zulässig.\n")
                        .type(MediaType.TEXT_PLAIN)
                        .build();
            }
            files.remove(filename);

            try {
                persistDelete(filename);
            } catch (IOException e) {
                e.printStackTrace();
                return Response.status(Response.Status.INTERNAL_SERVER_ERROR)
                        .entity("Das Löschen konnte nicht persistiert werden.\n")
                        .type(MediaType.TEXT_PLAIN)
                        .build();
            }
        }

        return Response.ok("Datei gelöscht.\n").build();
    }

    private static void persistFileMeta(MWFileMetaData meta) throws IOException {
        synchronized (JOURNAL_LOCK) {
            FileOutputStream fos = new FileOutputStream(JOURNAL_FILE, true);
            try (DataOutputStream dos = new DataOutputStream(new BufferedOutputStream(fos))) {
                dos.writeByte('M');
                meta.writeTo(dos);
                dos.flush();
                fos.getChannel().force(true);
            }
        }
    }

    private static void persistDelete(String filename) throws IOException {
        synchronized (JOURNAL_LOCK) {
            FileOutputStream fos = new FileOutputStream(JOURNAL_FILE, true);
            try (DataOutputStream dos = new DataOutputStream(new BufferedOutputStream(fos))) {
                dos.writeByte('D');
                dos.writeUTF(filename);
                dos.flush();
                fos.getChannel().force(true);
            }
        }
    }

    private static void loadStateFromJournal() {
        File f = new File(JOURNAL_FILE);
        if (!f.exists()) {
            System.out.println("Kein Journal gefunden, starte mit leerem Zustand.");
            return;
        }

        System.out.println("Lese Journal aus '" + JOURNAL_FILE + "' ...");

        try (DataInputStream dis = new DataInputStream(
                new BufferedInputStream(new FileInputStream(f)))) {

            while (true) {
                byte entryType;
                try {
                    entryType = dis.readByte();
                } catch (EOFException eof) {
                    break; // Ende der Datei erreicht
                }

                switch (entryType) {
                    case 'M': {
                        MWFileMetaData meta = MWFileMetaData.readFrom(dis);
                        files.put(meta.getFileName(), meta);
                        break;
                    }
                    case 'D': {
                        String filename = dis.readUTF();
                        files.remove(filename);
                        break;
                    }
                    default:
                        // Unbekannter Eintragstyp -> ggf. ignorieren oder loggen
                        System.err.println("Unbekannter Journal-Eintragstyp: " + entryType);
                        break;
                }
            }

            System.out.println("Journal geladen, Anzahl Dateien: " + files.size());

        } catch (Exception e) {
            System.err.println("Fehler beim Lesen des Journals: " + e.getMessage());
            e.printStackTrace();
        }
    }


    //Metadaten zu einer Datei im verteilten Dateisystem
    public static class MWFileMetaData {

        private String fileName;
        private long fileSize;

        private java.util.List<MWBlockLocation> blocks = new java.util.ArrayList<>();

        private String leaseId;

        private long leaseExpiration;

        public MWFileMetaData() {
        }

        public MWFileMetaData(String fileName, long fileSize) {
            this.fileName = fileName;
            this.fileSize = fileSize;
        }

        public String getFileName() {
            return fileName;
        }

        public void setFileName(String fileName) {
            this.fileName = fileName;
        }

        public long getFileSize() {
            return fileSize;
        }

        public void setFileSize(long fileSize) {
            this.fileSize = fileSize;
        }

        public java.util.List<MWBlockLocation> getBlocks() {
            return blocks;
        }

        public void setBlocks(java.util.List<MWBlockLocation> blocks) {
            this.blocks = blocks;
        }

        public void addBlock(MWBlockLocation blockLocation) {
            this.blocks.add(blockLocation);
        }

        // Lease Hiflsmethoden

        public boolean hasValidLease() {
            return leaseId != null & System.currentTimeMillis() < leaseExpiration;
        }

        public boolean isLeaseValid (String leaseId) {
            return hasValidLease() && this.leaseId.equals(leaseId);
        }

        public String acquireLease(long durationMillis) {
            this.leaseId = java.util.UUID.randomUUID().toString();
            this.leaseExpiration = System.currentTimeMillis() + durationMillis;
            return this.leaseId;
        }

        public void renewLease(long durationMillis) {
            if (leaseId != null) {
                this.leaseExpiration = System.currentTimeMillis() + durationMillis;
            }
        }

        public void clearLease() {
            this.leaseId = null;
            this.leaseExpiration = 0L;
        }

        public String getLeaseId () {
            return leaseId;
        }


        public void writeTo(DataOutputStream dos) throws java.io.IOException {
            dos.writeUTF(fileName);
            dos.writeLong(fileSize);

            dos.writeInt(blocks.size());
            for (MWBlockLocation b : blocks) {
                dos.writeUTF(b.getBlockId());
                dos.writeUTF(b.getHost());
                dos.writeInt(b.getPort());
            }

            boolean hasLease = (leaseId != null);
            dos.writeBoolean(hasLease);
            if (hasLease) {
                dos.writeUTF(leaseId);
            }

            dos.writeLong(leaseExpiration);
        }

        public static MWFileMetaData readFrom(DataInputStream dis) throws java.io.IOException {
            String fileName = dis.readUTF();
            long fileSize = dis.readLong();

            MWFileMetaData meta = new MWFileMetaData(fileName, fileSize);

            int numBlocks = dis.readInt();
            for (int i = 0; i < numBlocks; i++) {
                String blockId = dis.readUTF();
                String host = dis.readUTF();
                int port = dis.readInt();
                meta.addBlock(new MWBlockLocation(blockId, host, port));
            }

            boolean hasLease = dis.readBoolean();
            if (hasLease) {
                meta.leaseId = dis.readUTF();
            } else {
                meta.leaseId = null;
            }

            meta.leaseExpiration = dis.readLong();

            return meta;
        }
    }


    //Beschreibt einen Datenblock und seinen Speicherort (Datanode).
    public static class MWBlockLocation {

        private String blockId;
        private String host;
        private int port;

        public MWBlockLocation() {
        }

        public MWBlockLocation(String blockId, String host, int port) {
            this.blockId = blockId;
            this.host = host;
            this.port = port;
        }

        public String getBlockId() {
            return blockId;
        }

        public void setBlockId(String blockId) {
            this.blockId = blockId;
        }

        public String getHost() {
            return host;
        }

        public void setHost(String host) {
            this.host = host;
        }

        public int getPort() {
            return port;
        }

        public void setPort(int port) {
            this.port = port;
        }
    }

    public static class DatanodeInfo {

        private final String host;
        private final int port;
    
        public DatanodeInfo(String host, int port) {
            this.host = host;
            this.port = port;
        }
    
        public String getHost() { 
            return host; 
        }
    
        public int getPort() { 
            return port; 
        }
    }

    private static DatanodeInfo chooseDatanode() {
        if (datanodes.isEmpty()) {
            return null;
        }
        int index = Math.floorMod(
                nextDatanodeIndex.getAndIncrement(),
                datanodes.size()
        );
        return datanodes.get(index);
    }
    

    public static void main(String[] args) throws IOException {

        final int port = 60998;
        final URI baseUri = URI.create("http://0.0.0.0:" + port + "/");

        if (args.length == 0) {
            System.err.println("WARNUNG: Keine Datanodes übergeben! " + "Block-Allokation (/alloc) wird nicht funktionieren.");
                    
        } else {
            for (String arg : args) {
                String[] parts = arg.split(":");
                if (parts.length != 2) {
                    System.err.println("Ungültiges Datanode-Argument (erwartet host:port): " + arg);
                    continue;
                }
                String host = parts[0];
                int dataNodePort;
                try {
                    dataNodePort = Integer.parseInt(parts[1]);
                } catch (NumberFormatException e) {
                    System.err.println("Ungültiger Port in Datanode-Argument: " + arg);
                    continue;
                }
                datanodes.add(new DatanodeInfo(host, dataNodePort));
                System.out.println("Registrierter Datanode: " + host + ":" + dataNodePort);
            }
        }

        loadStateFromJournal();

        final ResourceConfig config = new ResourceConfig(MWNameNode.class);

        HttpServer server = GrizzlyHttpServerFactory.createHttpServer(baseUri, config);

        System.out.println("MWNameNode läuft auf " + baseUri + "namenode");
        System.out.println("Mit CTRL+C stoppen.");

        try {
            Thread.currentThread().join();
        } catch (InterruptedException e) {
            System.err.println("Server-Thread unterbrochen, fahre herunter...");
            server.shutdownNow();
        }
    }
}

