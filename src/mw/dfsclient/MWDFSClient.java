package mw.dfsclient;

import mw.namenode.dto.*;

import java.io.*;
import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import javax.ws.rs.client.Client;
import javax.ws.rs.client.ClientBuilder;
import javax.ws.rs.client.WebTarget;
import javax.ws.rs.core.Response;

public class MWDFSClient {
    // JAX-RS HTTP Client to reach namenode specified at command line
    private final WebTarget namenode;

    public MWDFSClient(String namenode_str) {
        Client client = ClientBuilder.newBuilder().
                connectTimeout(5,TimeUnit.SECONDS)
                .readTimeout(10,TimeUnit.SECONDS).build();
        namenode = client.target("http://" + namenode_str + ":60998/namenode");
    }


    // ##############################
    // # LOW-LEVEL PROTOCOL HELPERS #
    // ##############################


    private void uploadBlock(String datanodeLocation, String blockId, byte[] data) throws MWWebServiceException {
        final int MAX_BLOCK_SIZE = 1048576;
        if (data.length > MAX_BLOCK_SIZE) {
            throw new MWWebServiceException("Block size exceeds maximum of 1 MiB (1048576 bytes)");
        }

        try {
            Client client = ClientBuilder.newBuilder().
                    connectTimeout(5,TimeUnit.SECONDS)
                    .readTimeout(10,TimeUnit.SECONDS).build();
            WebTarget datanode = client.target("http://" + datanodeLocation + ":38667/datablock/" + blockId);

            Response response = datanode.request()
                    .post(javax.ws.rs.client.Entity.entity(data, "application/octet-stream"));

            int status = response.getStatus();
            if (status != 200 && status != 201) {
                String errorMsg = response.readEntity(String.class);
                throw new MWWebServiceException("Failed to upload block: HTTP " + status + " - " + errorMsg);
            }

            response.close();
            client.close();
        } catch (Exception e) {
            if (e instanceof MWWebServiceException) {
                throw (MWWebServiceException) e;
            }
            throw new MWWebServiceException("Error uploading block to datanode: " + e.getMessage(), e);
        }
    }

    private byte[] downloadBlock(String datanodeLocation, String blockId) throws MWWebServiceException {
        try {
            Client client = ClientBuilder.newBuilder().
                    connectTimeout(5,TimeUnit.SECONDS)
                    .readTimeout(10,TimeUnit.SECONDS).build();
            WebTarget datanode = client.target("http://" + datanodeLocation + ":38667/datablock/"+ blockId);

            Response response = datanode.request()
                    .accept("application/octet-stream")
                    .get();

            int status = response.getStatus();
            if (status == 404) {
                response.close();
                client.close();
                throw new MWWebServiceException("Block not found on datanode: " + blockId);
            }
            if (status != 200) {
                String errorMsg = response.readEntity(String.class);
                response.close();
                client.close();
                throw new MWWebServiceException("Failed to download block: HTTP " + status + " - " + errorMsg);
            }

            byte[] data = response.readEntity(byte[].class);

            response.close();
            client.close();

            return data;
        }
        catch (Exception e) {
            if (e instanceof MWWebServiceException) {
                throw (MWWebServiceException) e;
            }
            throw new MWWebServiceException("Error downloading block from datanode: " + e.getMessage(), e);
        }
    }

    private void releaseLease(String filename, UUID leaseId) throws MWWebServiceException {
        Response unlockResponse = namenode.path(filename).path("unlock")
                .queryParam("leaseId", leaseId.toString())
                .request()
                .post(javax.ws.rs.client.Entity.text(""));

        if (unlockResponse.getStatus() == Response.Status.OK.getStatusCode()) {
            System.out.println("Lease released.");
        } else {
            unlockResponse.close();
            throw new MWWebServiceException("Failed to release lease: " + unlockResponse.getStatus());
        }
        unlockResponse.close();
    }

    private void commitBlock(BlockAllocationDTO allocation, int currentFileSize, String filename, UUID leaseId) throws MWWebServiceException {
        List<BlockLocationDTO> blockList = new ArrayList<>();
        blockList.add(new BlockLocationDTO(allocation.blockId() , allocation.locations()));

        CommitMetadataRequestDTO commitRequest =
                new CommitMetadataRequestDTO(leaseId, currentFileSize, blockList);

        Response commitResponse = namenode.path(filename).path("commit").request()
                .post(javax.ws.rs.client.Entity.json(commitRequest));

        if (commitResponse.getStatus() != 200) {
            String errorMsg = commitResponse.readEntity(String.class);
            commitResponse.close();
            throw new MWWebServiceException("Failed to commit metadata: HTTP " + commitResponse.getStatus() + " - " + errorMsg);
        }
        commitResponse.close();
    }

    private BlockAllocationDTO allocateBlock(String filename, int replicas) throws MWWebServiceException {
        Response allocResponse = namenode.path(filename).path("alloc")
                .queryParam("replicationFactor", replicas)
                .request()
                .post(javax.ws.rs.client.Entity.text(""));

        if (allocResponse.getStatus() != 200) {
            String errorMsg = allocResponse.readEntity(String.class);
            allocResponse.close();
            throw new MWWebServiceException("Failed to allocate block: HTTP " + allocResponse.getStatus() + " - " + errorMsg);
        }

        BlockAllocationDTO allocation = allocResponse.readEntity(mw.namenode.dto.BlockAllocationDTO.class);
        allocResponse.close();
        return allocation;
    }

    private UUID acquireLease(String filename, final int max_retries) throws MWWebServiceException {
        final int RETRY_DELAY_MS = 5000;

        for (int attempt = 1; attempt <= max_retries; attempt++) {
            try {
                Response response = namenode.path(filename).path("lock").request()
                        .post(javax.ws.rs.client.Entity.text(""));

                if (response.getStatus() == Response.Status.OK.getStatusCode()) {
                    mw.namenode.dto.LeaseDTO lease = response.readEntity(mw.namenode.dto.LeaseDTO.class);
                    response.close();
                    System.out.println("Lease acquired: " + lease.leaseId());
                    return lease.leaseId();
                } else if (response.getStatus() == Response.Status.CONFLICT.getStatusCode()) {
                    response.close();
                    if (attempt < max_retries) {
                        System.out.println("File is locked. Retry attempt " + attempt + "/" + max_retries + "...");
                        synchronized (this) {
                            wait(RETRY_DELAY_MS);
                        }
                    }
                } else {
                    String errorMsg = response.readEntity(String.class);
                    response.close();
                    throw new MWWebServiceException("Failed to acquire lease: HTTP " + response.getStatus() + " - " + errorMsg);
                }
            } catch (InterruptedException e) {
                throw new MWWebServiceException("Interrupted while waiting for lease", e);
            }
        }
        return null;
    }

    // ###########################
    // # COMMAND IMPLEMENTATIONS #
    // ###########################


    private void listFiles() throws MWWebServiceException {
        try {
            Response response = namenode.request()
                    .accept("application/json")
                    .get();

            int status = response.getStatus();
            if (status != 200) {
                String errorMsg = response.readEntity(String.class);
                response.close();
                throw new MWWebServiceException("Failed to list files: HTTP " + status + " - " + errorMsg);
            }

            FileSummaryDTO[] files = response.readEntity(mw.namenode.dto.FileSummaryDTO[].class);
            response.close();

            if (files.length == 0) {
                System.out.println("No files in the distributed file system.");
            } else {
                System.out.println("Files in distributed file system:");
                for (mw.namenode.dto.FileSummaryDTO file : files) {
                    System.out.printf("  %-40s %15d bytes%n", file.name(), file.size());
                }
            }
        } catch (Exception e) {
            if (e instanceof MWWebServiceException) {
                throw (MWWebServiceException) e;
            }
            throw new MWWebServiceException("Error listing files: " + e.getMessage(), e);
        }
    }

    private void uploadFile(String path, int replicas) throws MWWebServiceException {
        // Extract filename from path
        File localFile = new File(path);
        if (!localFile.exists() || !localFile.canRead()) {
            throw new MWWebServiceException("Cannot read local file: " + path);
        }

        String filename = localFile.getName();
        long localFileSize = localFile.length();

        final int MAX_RETRIES = 5;
        UUID leaseId = null;

        try {
            // Acquire lease with retry logic
            leaseId = acquireLease(filename, MAX_RETRIES);
        } catch (MWWebServiceException e) {
            System.err.println(e.getMessage());
        }

        if (leaseId == null) {
            System.err.println(leaseId + " was never acquired.");
            return;
        }

        // Start lease renewal thread
        final UUID finalLeaseId = leaseId;
        final String finalFilename = filename;

        ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(1);
        Runnable renewLeaseTask = () -> {
            Response response = namenode.path(finalFilename).path("lock")
                    .queryParam("leaseId", finalLeaseId.toString())
                    .request()
                    .post(javax.ws.rs.client.Entity.text(""));
            if (response.getStatus() == 200) {
                System.out.println("renewing lease '" + finalLeaseId + "'");
                response.close();
            } else {
                response.close();
                System.err.println("Warning: Failed to renew lease");
            }
        };
        scheduler.scheduleAtFixedRate(renewLeaseTask, 55, 55, TimeUnit.SECONDS);

        // Check if file exists on namenode (to determine create vs append mode)
        long existingSize = 0;
        int sizeToFill = 0;
        final int BLOCK_SIZE = 1048576; // 1 MiB
        UUID lastBlockId = UUID.randomUUID(); //TODO
        List<String> lastBlockLocations = new ArrayList<>();
        long bytesToUpload = 0;
        long startOffset = 0;

        try {
            javax.ws.rs.core.Response response = namenode.path(filename).request()
                    .accept("application/json")
                    .get();
            if (response.getStatus() == 200) {
                FileMetadataDTO metadata = response.readEntity(mw.namenode.dto.FileMetadataDTO.class);
                existingSize = metadata.size();
                if(existingSize == 0) {
                    bytesToUpload = localFileSize;
                    System.out.println("Creating new file '" + filename + "' (" + bytesToUpload + " bytes).");
                }else{
                    sizeToFill = (int) (metadata.blocks().size() * BLOCK_SIZE - metadata.size());
                    lastBlockId = metadata.blocks().get(metadata.blocks().size() - 1).blockId();
                    lastBlockLocations = metadata.blocks().get(metadata.blocks().size() - 1).locations();
                    bytesToUpload = localFileSize - existingSize;
                    if (bytesToUpload <= 0) {
                        System.out.println("System is append only !!!");
                        scheduler.shutdown();
                        return;
                    }
                    startOffset = existingSize;
                    System.out.println("Appending " + bytesToUpload + " bytes to existing file.");
                    System.out.println("File exists (size: " + existingSize + " bytes). Appending new data...");
                }
            } else {
                String errorMsg = response.readEntity(String.class);
                response.close();
                scheduler.shutdown();
                throw new MWWebServiceException("Error retrieving file metadata " + errorMsg);
            }
            response.close();

        } catch (Exception ignored) {
            scheduler.shutdown();
            throw new MWWebServiceException("Error retrieving file metadata");
        }

        // Read local file and upload blocks
        try (FileInputStream fis = new FileInputStream(localFile)) {
            long skipped = fis.skip(startOffset);
            if (skipped != startOffset) {
                throw new MWWebServiceException("Failed to skip to offset " + startOffset);
            }
            int currentFileSize = (int) existingSize;

            // check if we can fill lastBlock
            sizeToFill = (int) Math.min(sizeToFill, bytesToUpload);
            if (sizeToFill > 0) {
                byte[] buffer = new byte[sizeToFill];
                int totalread = fis.read(buffer, 0, sizeToFill);
                int succeeded = 0;
                for (String location : lastBlockLocations) {
                    try{
                        uploadBlock(location, lastBlockId.toString(), buffer);
                        succeeded++;
                    }catch(MWWebServiceException e){
                        System.err.println("Couldn't upload block :" + lastBlockId + " to datanode :" + location);
                    }
                }
                if(succeeded > 0){
                    System.err.println("uploaded " + sizeToFill + " bytes");
                }else{
                    System.err.println("Couldn't upload entire file to dfs");
                    return;
                }
                currentFileSize += totalread;
                try{
                    BlockAllocationDTO allocation = new BlockAllocationDTO(lastBlockId,lastBlockLocations);
                    commitBlock(allocation,currentFileSize,filename,leaseId);
                }catch (MWWebServiceException e) {
                    System.err.println("Couldn't commit block " + e.getMessage());
                    return;
                }
                bytesToUpload -= sizeToFill;
            }

            long fullBlocks = Math.floorDiv(bytesToUpload, BLOCK_SIZE);
            int remainderBlockSize = (int) (bytesToUpload - (fullBlocks * BLOCK_SIZE));

            // upload full blocks
            for (int i = 0; i < fullBlocks; i++) {
                byte[] buffer = new byte[BLOCK_SIZE];
                int totalread = fis.read(buffer, 0, BLOCK_SIZE);
                BlockAllocationDTO allocation;
                try {
                    allocation = allocateBlock(finalFilename, replicas);
                } catch (MWWebServiceException e) {
                    System.err.println("Couldn't allocate block " + e.getMessage());
                    return;
                }
                // Upload block to all allocated datanodes
                int succeeded = 0;
                for (String location : allocation.locations()) {
                    try{
                        uploadBlock(location, allocation.blockId().toString(), buffer);
                        succeeded++;
                    }catch(MWWebServiceException e){
                        System.err.println("Couldn't upload block :" + lastBlockId + " to datanode :" + location);
                    }
                }
                if(succeeded > 0){
                    System.err.println("uploaded " + BLOCK_SIZE + " bytes");
                }else{
                    System.err.println("Couldn't upload entire file to dfs");
                    return;
                }
                currentFileSize += totalread;

                try {
                    commitBlock(allocation, currentFileSize, filename, finalLeaseId);
                } catch (MWWebServiceException e) {
                    System.err.println("Couldn't commit block " + e.getMessage());
                    return;
                }
            }

            // upload remainder block
            if (remainderBlockSize > 0) {
                byte[] buffer = new byte[remainderBlockSize];
                int totalRead = fis.read(buffer, 0, remainderBlockSize);
                BlockAllocationDTO allocation;
                try {
                    allocation = allocateBlock(finalFilename, replicas);
                } catch (MWWebServiceException e) {
                    System.err.println("Couldn't allocate block " + e.getMessage());
                    return;
                }
                int  succeeded = 0;
                for (String location : allocation.locations()) {
                    try{
                        uploadBlock(location, allocation.blockId().toString(), buffer);
                        succeeded++;
                    }catch(MWWebServiceException e){
                        System.err.println("Couldn't upload block :" + lastBlockId + " to datanode :" + location);
                    }
                }
                if(succeeded > 0){
                    System.err.println("uploaded " + remainderBlockSize + " bytes");
                }else{
                    System.err.println("Couldn't upload entire file to dfs");
                    return;
                }
                currentFileSize += totalRead;
                try {
                    commitBlock(allocation, currentFileSize, filename, finalLeaseId);
                } catch (MWWebServiceException e) {
                    System.err.println("Couldn't commit block " + e.getMessage());
                    return;
                }
            }
            System.out.println("File upload complete. Total size: " + currentFileSize + " bytes");

        } catch (IOException e) {
            throw new MWWebServiceException("Error uploading local file: " + e.getMessage(), e);
        } finally {
            scheduler.shutdown(); //TODO maybe force stop him ??
            // Release lease
            try {
                releaseLease(finalFilename, finalLeaseId);
            } catch (Exception e) {
                System.err.println("Warning: Failed to release lease: " + e.getMessage());
            }
        }
    }

    private void downloadFile(String path) throws MWWebServiceException {
        File targetFile = new File(path);
        String filename = targetFile.getName();

        System.out.println("Retrieving metadata for file: " + filename);
        Response metadataResponse = namenode.path(filename).request()
                .accept("application/json")
                .get();

        if (metadataResponse.getStatus() == Response.Status.NOT_FOUND.getStatusCode()) {
            metadataResponse.close();
            throw new MWWebServiceException("File not found on namenode: " + filename);
        }

        FileMetadataDTO metadata = metadataResponse.readEntity(mw.namenode.dto.FileMetadataDTO.class);
        metadataResponse.close();

        System.out.println("File size: " + metadata.size() + " bytes, Blocks: " + metadata.blocks().size());

        File parentDir = targetFile.getParentFile();
        if (parentDir != null && !parentDir.exists()) {
            if (!parentDir.mkdirs()) {
                throw new MWWebServiceException("Failed to create directory: " + parentDir.getAbsolutePath());
            }
        }

        try (FileOutputStream fos = new FileOutputStream(targetFile)) {
            int blockNumber = 0;
            for (BlockLocationDTO blockLocation : metadata.blocks()) {
                blockNumber++;
                System.out.println("Downloading block " + blockNumber + "/" + metadata.blocks().size() +
                        " (ID: " + blockLocation.blockId() + ")");

                byte[] blockData = null;
                Exception lastException = null;

                for (String datanodeLocation : blockLocation.locations()) {
                    try {
                        blockData = downloadBlock(datanodeLocation, blockLocation.blockId().toString());
                        System.out.println("  Successfully downloaded from " + datanodeLocation +
                                " (" + blockData.length + " bytes)");
                        break;
                    } catch (Exception e) {
                        lastException = e;
                        System.err.println("  Failed to download from " + datanodeLocation + ": " + e.getMessage());
                    }
                }
                if (blockData == null) {
                    fos.close();
                    targetFile.delete();
                    throw new MWWebServiceException(
                            "Failed to download block " + blockLocation.blockId() +
                                    " from all replicas. Last error: " +
                                    (lastException != null ? lastException.getMessage() : "Unknown"),
                            lastException);
                }
                fos.write(blockData);
            }
            fos.flush();
            fos.getFD().sync();
            fos.close();

            System.out.println("File download complete: " + path + " (" + metadata.size() + " bytes)");

        } catch (IOException e) {
            if (targetFile.exists()) {
                targetFile.delete();
            }
            throw new MWWebServiceException("I/O error writing to local file: " + e.getMessage(), e);
        }
    }

    private void removeFile(String path) throws MWWebServiceException {

        File file = new java.io.File(path);
        String filename = file.getName();

        System.out.println("Removing file: " + filename);

        javax.ws.rs.core.Response response = namenode.path(filename).request().delete();

        int status = response.getStatus();

        if (status == Response.Status.NO_CONTENT.getStatusCode()) {
            response.close();
            System.out.println("File removed successfully: " + filename);
        } else if (status == Response.Status.NOT_FOUND.getStatusCode()) {
            response.close();
            throw new MWWebServiceException("File not found: " + filename);
        } else if (status == Response.Status.CONFLICT.getStatusCode()) {
            response.close();
            throw new MWWebServiceException("File is currently locked and cannot be removed: " + filename);
        } else {
            String errorMsg = response.readEntity(String.class);
            response.close();
            throw new MWWebServiceException("Failed to remove file: HTTP " + status + " - " + errorMsg);
        }
    }


    // #########
    // # SHELL #
    // #########

    public void shell() {
        // Create input reader and process commands
        BufferedReader commandLine = new BufferedReader(new InputStreamReader(System.in));
        while (true) {
            // Print prompt
            System.out.print("[DFS]> ");
            System.out.flush();

            // Read next line
            String command;
            try {
                command = commandLine.readLine();
            } catch (IOException ioe) {
                break;
            }
            if (command == null) break;
            if (command.isEmpty()) continue;

            // Prepare command
            String[] args = splitUnescapeArgs(command);
            if (args.length == 0) continue;
            args[0] = args[0].toLowerCase();

            try {
                // Process command
                boolean loop = processCommand(args);
                if (!loop) break;
            } catch (IllegalArgumentException iae) {
                System.err.println(iae.getMessage());
            } catch (MWWebServiceException wse) {
                System.err.println("Web service error: " + wse.getMessage());
            }
        }

        // Close input reader
        try {
            commandLine.close();
        } catch (IOException ioe) {
            // Ignore
        }
    }

    // Internal function for argument parsing. Do not use.
    private static String[] splitUnescapeArgs(String x) {
        boolean quoted = false, escaping = false;
        LinkedList<String> result = new LinkedList<>();
        StringBuilder sb = new StringBuilder();

        for (int i = 0; i < x.length(); i++) {
            Character c = x.charAt(i);

            if (escaping) {
                escaping = false;
                sb.append(c);
                continue;
            }

            if (c == '\\') {
                escaping = true;
                continue;
            }
            if (c == '"') {
                quoted = !quoted;
                continue;
            }
            if (Character.isWhitespace(c) && !quoted) {
                if (sb.isEmpty()) continue;

                result.add(sb.toString());
                sb = new StringBuilder();
                continue;
            }
            sb.append(c);
        }
        if (!sb.isEmpty()) result.add(sb.toString());
        return result.toArray(new String[0]);
    }

    public boolean processCommand(String[] args) throws MWWebServiceException {
        switch (args[0]) {
            case "help":
            case "h":
                System.out.println("""
                        The following commands are available:
                          help                     Print this text
                          list                     List current directory content
                          upload <file> [replicas] Uploads file to current directory
                          download <file>          Download given file
                          remove <file>            Delete given file
                          quit                     Exit this program"""
                );
                break;
            case "list":
            case "ls":
                if (args.length > 1) throw new IllegalArgumentException("Usage: list");
                listFiles();
                break;
            case "upload":
            case "up":
            case "u":
                if (args.length < 2 || args.length > 3)
                    throw new IllegalArgumentException("Usage: upload <file> [replicas]");

                int replicas = 1;
                if (args.length == 3) replicas = tryParseInt(args[2], -1);
                if (replicas < 1 || replicas > 100) {
                    throw new IllegalArgumentException("Bad number of replicas specified.");
                }

                uploadFile(args[1], replicas);
                break;
            case "download":
            case "down":
            case "d":
                if (args.length != 2) throw new IllegalArgumentException("Usage: download <file>");
                downloadFile(args[1]);
                break;
            case "remove":
            case "rm":
                if (args.length != 2) throw new IllegalArgumentException("Usage: remove <file>");
                removeFile(args[1]);
                break;
            case "exit":
            case "quit":
            case "x":
            case "q":
                return false;
            default:
                throw new IllegalArgumentException("Unknown command: " + args[0] + "\nUse \"help\" to list available commands");
        }
        return true;
    }

    @SuppressWarnings("SameParameterValue")
    private static int tryParseInt(String str, int fallback) {
        try {
            return Integer.parseInt(str);
        } catch (NumberFormatException ignore) {
        }
        return fallback;
    }

    public static void main(String[] args) {
        if (args.length != 1) {
            System.err.println("Usage: MWDFSClient <namenode>");
            System.exit(1);
        }

        new MWDFSClient(args[0]).shell();
    }
}
