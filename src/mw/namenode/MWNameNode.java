package mw.namenode;

import mw.client.MWWebServiceException;
import mw.namenode.dto.*;
import mw.namenode.log.LogData;
import mw.namenode.log.LogEntry;
import org.glassfish.jersey.grizzly2.httpserver.GrizzlyHttpServerFactory;
import org.glassfish.jersey.server.ResourceConfig;
import mw.client.MWRegistryClient;
import javax.inject.Singleton;
import javax.ws.rs.*;
import javax.ws.rs.core.MediaType;
import javax.ws.rs.core.Response;
import javax.ws.rs.core.UriBuilder;
import java.net.URI;
import java.time.Instant;
import java.util.*;

@Singleton
@Path("/namenode")
public class MWNameNode {

    private final MWRegistryClient registryClient = new  MWRegistryClient();
    private final List<String> dataNodeAdresses;
    private static final Hashtable<String,MWFileMetaData> fileIndex = new Hashtable<>();
    private final long leaseExpiration = 60; // in seconds
    private final LogManager logManager = new LogManager("mw/namenode/log/namenode.log");
    private final NameNodeOperations operations = new NameNodeOperations(logManager);

    private List<String> getDataNodeAdresses() {
        try {
            String dataNodeService = "runningDataNodes";
            String dataNodeGroup = "gruppe8";
            String[] vmIds = registryClient.listKeys(dataNodeGroup, dataNodeService);
            List<String> vmAddresses = new ArrayList<>();
            for (String id : vmIds) {
                String address = registryClient.getValue(dataNodeGroup, dataNodeService, id);
                if (address != null && !address.isBlank()) {
                    vmAddresses.add(address);
                }
            }
            return vmAddresses;
        } catch (MWWebServiceException e) {
            return null;
        }
    }
    public MWNameNode() {
        this.dataNodeAdresses = getDataNodeAdresses();
        this.replayLog();
    }

    private void replayLog(){
        List<LogEntry> logEntries = logManager.readLog();
        for(LogEntry logEntry : logEntries){
            LogData data = logEntry.logData();
            switch (logEntry.operation() ){
                case 0:
                    operations.acquireLease(data.fileName(),data.leaseId(),fileIndex,leaseExpiration,Instant.ofEpochMilli(data.epochMillis()),data.createdId(),true);
                    break;
                case 1:
                    operations.releaseLease(data.fileName(),data.leaseId(),fileIndex,leaseExpiration,Instant.ofEpochMilli(data.epochMillis()),true);
                    break;
                case 2:
                    operations.allocateBlock(data.fileName(), (int) data.ReplicationFactor(),fileIndex,data.dataNodeAddresses(),data.createdId(),true);
                    break;
                case 3:
                    operations.commitMetadata(data.fileName(),data.commitData(),fileIndex,leaseExpiration,Instant.ofEpochMilli(data.epochMillis()),true);
                    break;
                default:
                    operations.deleteFile(data.fileName(),fileIndex,leaseExpiration,Instant.ofEpochMilli(data.epochMillis()),true);
                    break;

            }
        }
    }
    /**
     * 2.1 List All Files
     * GET /namenode
     * Retrieve a list of all files stored in the distributed file system.
     */
    @GET
    @Produces(MediaType.APPLICATION_JSON)
    public synchronized Response listAllFiles() {
        return operations.listAllFiles(fileIndex);
    }

    /**
     * 2.2 Get File Metadata
     * GET /namenode/{filename}
     * Retrieve detailed metadata for a specific file, including block locations.
     */
    @GET
    @Path("{filename}")
    @Produces(MediaType.APPLICATION_JSON)
    public synchronized Response getFileMetadata(@PathParam("filename") String filename) {
        return operations.getFileMetadata(filename, fileIndex);
    }

    /**
     * 2.3 Acquire Lease
     * POST /namenode/{filename}/lock
     * Request an exclusive write lease on a file. If the file doesn't exist, it will be created.
     */
    @POST
    @Path("{filename}/lock")
    @Produces(MediaType.APPLICATION_JSON)
    public synchronized Response acquireLease(@PathParam("filename") String filename ,
                                 @QueryParam("leaseId") UUID leaseId) {

        UUID newLeaseId = UUID.randomUUID();
        Instant now = Instant.now();
        return operations.acquireLease(filename, leaseId, fileIndex, leaseExpiration, now, newLeaseId,false);
    }

    /**
     * 2.5 Release Lease
     * POST /namenode/{filename}/unlock
     * Explicitly release a lease before its expiration time.
     */
    @POST
    @Path("{filename}/unlock")
    public synchronized Response releaseLease(@PathParam("filename") String filename,
                                 @QueryParam("leaseId") UUID leaseId) {
        return operations.releaseLease(filename, leaseId, fileIndex, leaseExpiration, Instant.now(),false);

    }

    /**
     * 2.6 Allocate Block
     * POST /namenode/{filename}/alloc
     * Request allocation of a new data block for a file.
     * The namenode assigns a unique block ID and selects a datanode for storage.
     */
    @POST
    @Path("{filename}/alloc")
    @Produces(MediaType.APPLICATION_JSON)
    public synchronized Response allocateBlock(@PathParam("filename") String filename,
                                  @QueryParam("replicationFactor") @DefaultValue("1") int replicationFactor) {
        UUID blockId = UUID.randomUUID();
        replicationFactor = Math.min(dataNodeAdresses.size(), Math.max(1,replicationFactor));
        List<String> shuffledAddresses = new ArrayList<>(dataNodeAdresses);
        Collections.shuffle(shuffledAddresses);
        List<String> nodeAddresses =  shuffledAddresses.subList(0, replicationFactor);
        return operations.allocateBlock(filename, replicationFactor, fileIndex, nodeAddresses,blockId,false);

    }

    /**
     * 2.7 Commit Metadata Update
     * POST /namenode/{filename}/commit
     * Update file metadata including size and block list. Requires valid lease.
     */
    @POST
    @Path("{filename}/commit")
    @Consumes(MediaType.APPLICATION_JSON)
    public synchronized Response commitMetadata(@PathParam("filename") String filename,
                                   CommitMetadataRequestDTO commitData) {
        return operations.commitMetadata(filename, commitData, fileIndex, leaseExpiration,Instant.now(),false);

    }

    /**
     * 2.8 Delete File
     * DELETE /namenode/{filename}
     * Remove a file and its metadata from the namenode.
     * Does NOT delete blocks from datanodes.
     */
    @DELETE
    @Path("{filename}")
    public synchronized Response deleteFile(@PathParam("filename") String filename) {
        return operations.deleteFile(filename, fileIndex, leaseExpiration, Instant.now(),false);
    }

    /**
     * Main method to start the Namenode server
     */
    public static void main(String[] args) {
        final int port = 60998;

        URI uri = UriBuilder.fromUri("http://[::]/").port(port).build();
        ResourceConfig config = new ResourceConfig(MWNameNode.class);

        GrizzlyHttpServerFactory.createHttpServer(uri, config);
        System.out.println("Namenode server started on port " + port);
        System.out.println("Base URL: " + uri);
    }
}
