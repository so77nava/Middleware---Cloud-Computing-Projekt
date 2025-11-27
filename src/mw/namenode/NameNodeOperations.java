package mw.namenode;

import mw.namenode.dto.*;
import mw.namenode.log.LogEntry;

import javax.ws.rs.core.Response;
import java.time.Instant;
import java.util.*;


public class NameNodeOperations {

    private LogManager logManager;
    public NameNodeOperations(LogManager logManager) {
        this.logManager = logManager;
    }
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
                                long leaseExpiration,Instant now , UUID created,boolean isReplay) {
        if (leaseId != null) {
            return renewLease(filename, leaseId, fileIndex, leaseExpiration,now,isReplay);
        }


        if (!fileIndex.containsKey(filename)) {
            MWFileMetaData fileMetaData = new MWFileMetaData(filename);
            fileMetaData.setCurrentLeaseId(created);
            fileMetaData.setLastAskedLeaseTime(now);
            fileIndex.put(filename, fileMetaData);
            if(!isReplay) {
                logManager.logAcquireLease(filename, leaseId,now,created);
            }
            return Response.ok(new LeaseDTO(created, now.plusSeconds(leaseExpiration))).build();

        }
        MWFileMetaData fileMetaData = fileIndex.get(filename);
        if (fileMetaData.getLastAskedLeaseTime() != null &&
                now.isBefore(fileMetaData.getLastAskedLeaseTime().plusSeconds(leaseExpiration))) {
            return Response.status(Response.Status.CONFLICT).build();
        }

        fileMetaData.setCurrentLeaseId(created);
        fileMetaData.setLastAskedLeaseTime(now);
        if(!isReplay) {
            logManager.logAcquireLease(filename, leaseId,now,created);
        }
        return Response.ok(new LeaseDTO(created, now.plusSeconds(leaseExpiration))).build();
    }

    public Response renewLease(String filename, UUID leaseId,
                              Hashtable<String, MWFileMetaData> fileIndex,
                              long leaseExpiration, Instant now,boolean isReplay) {
        MWFileMetaData fileMetaData = fileIndex.get(filename);
        if (fileMetaData == null) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        if (!Objects.equals(fileMetaData.getCurrentLeaseId(), leaseId) ||
            now.isAfter(fileMetaData.getLastAskedLeaseTime().plusSeconds(leaseExpiration))) {
            return Response.status(Response.Status.CONFLICT).build();
        }

        fileMetaData.setLastAskedLeaseTime(now);
        if(!isReplay) {
            logManager.logAcquireLease(filename, leaseId,now,null);
        }
        return Response.ok(new LeaseDTO(leaseId, now.plusSeconds(leaseExpiration))).build();
    }

    public Response releaseLease(String filename, UUID leaseId,
                                Hashtable<String, MWFileMetaData> fileIndex,
                                long leaseExpiration,Instant now,boolean isReplay) {
        MWFileMetaData fileMetaData = fileIndex.get(filename);
        if (fileMetaData == null) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        if (!Objects.equals(fileMetaData.getCurrentLeaseId(), leaseId) ||
            now.isAfter(fileMetaData.getLastAskedLeaseTime().plusSeconds(leaseExpiration))) {
            return Response.status(Response.Status.CONFLICT).build();
        }

        fileMetaData.setLastAskedLeaseTime(null);
        fileMetaData.setCurrentLeaseId(null);
        if(!isReplay) {
            logManager.logReleaseLease(filename, leaseId,now);
        }
        return Response.ok().build();
    }

    public Response allocateBlock(String filename, int replicationFactor,
                                 Hashtable<String, MWFileMetaData> fileIndex,
                                 List<String> dataNodeAddresses,UUID createdBlockId,boolean isReplay) {
        MWFileMetaData fileMetaData = fileIndex.get(filename);
        if (fileMetaData == null) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }
        if(!isReplay) {
            logManager.logAllocateBlock(filename, replicationFactor,dataNodeAddresses,createdBlockId);
        }
        return Response.ok(new BlockAllocationDTO(createdBlockId, dataNodeAddresses)).build();
    }


    public Response commitMetadata(String filename, CommitMetadataRequestDTO commitData,
                                  Hashtable<String, MWFileMetaData> fileIndex,
                                  long leaseExpiration,Instant now,boolean isReplay) {
        MWFileMetaData fileMetaData = fileIndex.get(filename);
        if (fileMetaData == null) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        if (!Objects.equals(fileMetaData.getCurrentLeaseId(), commitData.leaseId()) ||
            now.isAfter(fileMetaData.getLastAskedLeaseTime().plusSeconds(leaseExpiration))) {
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
        if(!isReplay) {
            logManager.logCommitMetadata(filename, commitData,now);
        }
        return Response.ok().build();
    }

    public Response deleteFile(String filename,
                              Hashtable<String, MWFileMetaData> fileIndex,
                              long leaseExpiration,Instant now,boolean isReplay) {
        MWFileMetaData fileMetaData = fileIndex.get(filename);
        if (fileMetaData == null) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        if (fileMetaData.getCurrentLeaseId() != null &&
            fileMetaData.getLastAskedLeaseTime() != null &&
            now.isBefore(fileMetaData.getLastAskedLeaseTime().plusSeconds(leaseExpiration))) {
            return Response.status(Response.Status.CONFLICT).build();
        }

        fileIndex.remove(filename);
        if(!isReplay) {
            logManager.logDeleteFile(filename,now);
        }
        return Response.status(Response.Status.NO_CONTENT).build();
    }
}

