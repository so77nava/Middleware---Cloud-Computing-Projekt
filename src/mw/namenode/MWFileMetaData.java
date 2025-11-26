package mw.namenode;

import java.time.Instant;
import java.util.*;


public class MWFileMetaData {

    private final String filename;
    private final Instant dateCreated;
    private Instant lastModified;
    private long fileSize; // in bytes
    private final Hashtable<UUID,List<String>> blockLocations;
    private List<UUID> orderedBlockIds; //TODO quick dirty fix to ensure block in append order
    private UUID currentLeaseId;
    private Instant lastAskedLeaseTime;

    public MWFileMetaData(String filename) {
        this.filename = filename;
        this.dateCreated = Instant.now();
        this.lastModified = Instant.now();
        this.fileSize = 0;
        this.blockLocations = new Hashtable<>();
        currentLeaseId = null;
        lastAskedLeaseTime = null;
        orderedBlockIds = new ArrayList<>();
    }


    public MWFileMetaData(String filename, Instant dateCreated, Instant lastModified,
                          long fileSize, Hashtable<UUID,List<String>> blockLocattions) {
        this.filename = filename;
        this.dateCreated = dateCreated;
        this.lastModified = lastModified;
        this.fileSize = fileSize;
        this.blockLocations = blockLocattions;
        currentLeaseId = null;
        lastAskedLeaseTime = null;
    }

    public UUID getCurrentLeaseId() {
        return currentLeaseId;
    }

    public void setCurrentLeaseId(UUID currentLeaseId) {
        this.currentLeaseId = currentLeaseId;
    }

    public Instant getLastAskedLeaseTime() {
        return lastAskedLeaseTime;
    }
    public void setLastAskedLeaseTime(Instant lastAskedLeaseTime) {
        this.lastAskedLeaseTime = lastAskedLeaseTime;
    }

    public String getFilename() {
        return filename;
    }

    public Instant getDateCreated() {
        return dateCreated;
    }

    public Instant getLastModified() {
        return lastModified;
    }

    public long getFileSize() {
        return fileSize;
    }

    public List<UUID> getBlockIds() {
        return new ArrayList<>(orderedBlockIds);
    }

    public List<String> getBlockLocations(UUID blockId) {
        return blockLocations.get(blockId);
    }

    public void setFileSize(long fileSize) {
        this.fileSize = fileSize;
        updateLastModified();
    }

    public void appendBlockId(UUID blockId, List<String> blockLocations) {
        orderedBlockIds.add(blockId);
        this.blockLocations.put(blockId, blockLocations);
        updateLastModified();
    }

    public void updateLastModified() {
        this.lastModified = Instant.now();
    }


    public int getBlockCount() {
        return blockLocations.size();
    }


    public boolean isEmpty() {
        return blockLocations.isEmpty();
    }

    @Override
    public String toString() {
        return "FileMetadata{" +
                "filename='" + filename + '\'' +
                ", dateCreated=" + dateCreated +
                ", lastModified=" + lastModified +
                ", fileSize=" + fileSize +
                ", blockCount=" + blockLocations.size() +
                '}';
    }
}

