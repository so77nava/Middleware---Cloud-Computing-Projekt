package mw.namenode;

import mw.namenode.dto.*;

import javax.ws.rs.core.Response;
import java.time.Instant;
import java.util.*;


public class NameNodeOperations {


    public Response listAllFiles(Hashtable<String, MWFileMetaData> fileIndex) {
        List<FileSummaryDTO> files = new ArrayList<>();
        for (Map.Entry<String, MWFileMetaData> fileMetaData : fileIndex.entrySet()) {
            files.add(new FileSummaryDTO(
                fileMetaData.getValue().getFilename(),
                fileMetaData.getValue().getFileSize(),
                fileMetaData.getValue().getDateCreated(),
                fileMetaData.getValue().getLastModified()
            ));
        }
        return Response.ok(files).build();
    }

    public Response getFileMetadata(String filename, Hashtable<String, MWFileMetaData> fileIndex) {
        MWFileMetaData fileMetaData = fileIndex.get(filename);
        if (fileMetaData == null) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        List<BlockLocationDTO> blockLocations = new ArrayList<>();
        for (UUID blockId : fileMetaData.getBlockIds()) {
            blockLocations.add(new BlockLocationDTO(blockId, fileMetaData.getBlockLocations(blockId)));
        }

        FileMetadataDTO fileMetadataDTO = new FileMetadataDTO(
            fileMetaData.getFilename(),
            fileMetaData.getFileSize(),
            blockLocations
        );
        return Response.ok(fileMetadataDTO).build();
    }


    public Response acquireLease(String filename, UUID leaseId,
                                Hashtable<String, MWFileMetaData> fileIndex,
                                long leaseExpiration) {
        if (leaseId != null) {
            return renewLease(filename, leaseId, fileIndex, leaseExpiration);
        }

        UUID newLeaseId;
        if (!fileIndex.containsKey(filename)) {
            MWFileMetaData fileMetaData = new MWFileMetaData(filename);
            newLeaseId = UUID.randomUUID();
            fileMetaData.setCurrentLeaseId(newLeaseId);
            fileMetaData.setLastAskedLeaseTime(Instant.now());
            fileIndex.put(filename, fileMetaData);
            return Response.ok(new LeaseDTO(newLeaseId, Instant.now().plusSeconds(leaseExpiration))).build();

        }
        MWFileMetaData fileMetaData = fileIndex.get(filename);
        if (fileMetaData.getLastAskedLeaseTime() != null &&
                Instant.now().isBefore(fileMetaData.getLastAskedLeaseTime().plusSeconds(leaseExpiration))) {
            return Response.status(Response.Status.CONFLICT).build();
        }
        newLeaseId = UUID.randomUUID();
        fileMetaData.setCurrentLeaseId(newLeaseId);
        fileMetaData.setLastAskedLeaseTime(Instant.now());

        return Response.ok(new LeaseDTO(newLeaseId, Instant.now().plusSeconds(leaseExpiration))).build();
    }

    public Response renewLease(String filename, UUID leaseId,
                              Hashtable<String, MWFileMetaData> fileIndex,
                              long leaseExpiration) {
        MWFileMetaData fileMetaData = fileIndex.get(filename);
        if (fileMetaData == null) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        if (!Objects.equals(fileMetaData.getCurrentLeaseId(), leaseId) ||
            Instant.now().isAfter(fileMetaData.getLastAskedLeaseTime().plusSeconds(leaseExpiration))) {
            return Response.status(Response.Status.CONFLICT).build();
        }

        Instant now = Instant.now();
        fileMetaData.setLastAskedLeaseTime(now);
        return Response.ok(new LeaseDTO(leaseId, now.plusSeconds(leaseExpiration))).build();
    }

    public Response releaseLease(String filename, UUID leaseId,
                                Hashtable<String, MWFileMetaData> fileIndex,
                                long leaseExpiration) {
        MWFileMetaData fileMetaData = fileIndex.get(filename);
        if (fileMetaData == null) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        if (!Objects.equals(fileMetaData.getCurrentLeaseId(), leaseId) ||
            Instant.now().isAfter(fileMetaData.getLastAskedLeaseTime().plusSeconds(leaseExpiration))) {
            return Response.status(Response.Status.CONFLICT).build();
        }

        fileMetaData.setLastAskedLeaseTime(null);
        fileMetaData.setCurrentLeaseId(null);
        return Response.ok().build();
    }

    public Response allocateBlock(String filename, int replicationFactor,
                                 Hashtable<String, MWFileMetaData> fileIndex,
                                 List<String> dataNodeAddresses) {
        MWFileMetaData fileMetaData = fileIndex.get(filename);
        if (fileMetaData == null) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        UUID blockId = UUID.randomUUID();
        replicationFactor = Math.min(dataNodeAddresses.size(), Math.max(0,replicationFactor));
        List<String> shuffledAddresses = new ArrayList<>(dataNodeAddresses);
        Collections.shuffle(shuffledAddresses);
        List<String> nodeAddresses = shuffledAddresses.subList(0, replicationFactor);

        return Response.ok(new BlockAllocationDTO(blockId, nodeAddresses)).build();
    }


    public Response commitMetadata(String filename, CommitMetadataRequestDTO commitData,
                                  Hashtable<String, MWFileMetaData> fileIndex,
                                  long leaseExpiration) {
        MWFileMetaData fileMetaData = fileIndex.get(filename);
        if (fileMetaData == null) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        if (!Objects.equals(fileMetaData.getCurrentLeaseId(), commitData.leaseId()) ||
            Instant.now().isAfter(fileMetaData.getLastAskedLeaseTime().plusSeconds(leaseExpiration))) {
            return Response.status(Response.Status.CONFLICT).build();
        }

        fileMetaData.setFileSize(commitData.size());
        if(commitData.blocks() != null) {
            for (BlockLocationDTO blockLocation : commitData.blocks()) {
                if(!fileMetaData.getBlockIds().contains(blockLocation.blockId())){
                    fileMetaData.appendBlockId(blockLocation.blockId(), blockLocation.locations());
                }
            }
        }
        return Response.ok().build();
    }

    public Response deleteFile(String filename,
                              Hashtable<String, MWFileMetaData> fileIndex,
                              long leaseExpiration) {
        MWFileMetaData fileMetaData = fileIndex.get(filename);
        if (fileMetaData == null) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        if (fileMetaData.getCurrentLeaseId() != null &&
            fileMetaData.getLastAskedLeaseTime() != null &&
            Instant.now().isBefore(fileMetaData.getLastAskedLeaseTime().plusSeconds(leaseExpiration))) {
            return Response.status(Response.Status.CONFLICT).build();
        }

        fileIndex.remove(filename);
        return Response.status(Response.Status.NO_CONTENT).build();
    }
}

