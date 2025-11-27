package mw.namenode;
import com.fasterxml.jackson.databind.ObjectMapper;

import mw.namenode.dto.CommitMetadataRequestDTO;
import mw.namenode.log.LogData;
import mw.namenode.log.LogEntry;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Instant;
import java.util.*;

//TODO Handle dateCreated and lastModified attributes
public class LogManager {


    private final Path logFilePath;
    private final ObjectMapper mapper;
    FileOutputStream fileOutputStream;
    DataOutputStream dataOutputStream;
    FileInputStream fileInputStream;
    DataInputStream dataInputStream;

    public LogManager(String logFilePath) {
        Path BaseDir = Paths.get(System.getProperty("user.dir"));
        if(!BaseDir.endsWith("src")){
            BaseDir = BaseDir.resolve("src");
        }
        this.logFilePath = BaseDir.resolve(logFilePath);
        this.mapper = new ObjectMapper();
        mapper.findAndRegisterModules();
        ensureLogFileExists();
    }

    private void ensureLogFileExists() {
        try {
            fileOutputStream = new FileOutputStream(logFilePath.toFile(), true);
            dataOutputStream = new DataOutputStream(new BufferedOutputStream(fileOutputStream));
            fileInputStream = new FileInputStream(logFilePath.toFile());
            dataInputStream = new DataInputStream(new BufferedInputStream(fileInputStream));
        } catch (IOException e) {
            System.err.println("Failed to create WAL file: " + e.getMessage());
            throw new RuntimeException("Unable to initialize WAL", e);
        }
    }


    /**
     * Log an ACQUIRE_LEASE operation.
     */
    public boolean logAcquireLease(String filename, UUID leaseId, Instant now , UUID createdLeaseId) {
        LogEntry logEntry = new LogEntry((byte) 0, new LogData(filename, leaseId, null, 0,
                createdLeaseId, now.toEpochMilli(), null));
        return writeLogEntry(logEntry);
    }

    /**
     * Log a RELEASE_LEASE operation.
     */
    public boolean logReleaseLease(String filename, UUID leaseId,Instant now) {
        LogEntry logEntry = new LogEntry((byte) 1, new LogData(filename, leaseId, null, 0,
                null, now.toEpochMilli(), null));
        return writeLogEntry(logEntry);
    }

    public boolean logAllocateBlock(String filename, long replicationFactor,List<String> dataNodeAddresses,UUID createdBlockId) {
        LogEntry logEntry = new LogEntry((byte) 2, new LogData(filename, null, null,
                replicationFactor,createdBlockId,null,dataNodeAddresses));
        return writeLogEntry(logEntry);
    }

    /**
     * Log a COMMIT_METADATA operation.
     */
    public boolean logCommitMetadata(String filename,CommitMetadataRequestDTO commitData,Instant now) {
        LogEntry logEntry = new LogEntry((byte) 3, new LogData(filename, null, commitData, 0,
                null, now.toEpochMilli(), null));
        return writeLogEntry(logEntry);
    }

    /**
     * Log a DELETE_FILE operation.
     */
    public boolean logDeleteFile(String filename,Instant now) {
        LogEntry logEntry = new LogEntry((byte) 4, new LogData(filename, null, null, 0,
                null, now.toEpochMilli(), null));
        return writeLogEntry(logEntry);
    }


    private boolean writeLogEntry(LogEntry entry) {
        try {
            byte[] payload = mapper.writeValueAsString(entry).getBytes(StandardCharsets.UTF_8);
            dataOutputStream.writeInt(payload.length );
            dataOutputStream.write(payload);
            dataOutputStream.flush();
            fileOutputStream.getChannel().force(true);

        } catch (Exception e) {
            System.out.println("Error writing log entry: " + e.getMessage());
            e.printStackTrace();
            return false;
        }
        return true;
    }

    private LogEntry readLogEntry() {
        try {
            int length = dataInputStream.readInt();
            byte[] payload = new byte[length];
            dataInputStream.readFully(payload);
            return mapper.readValue(payload, LogEntry.class);
        }catch(Exception e) {
            System.out.println("Error reading log entry" + e.getMessage());
            return null;
        }
    }

    public List<LogEntry> readLog() {
        List<LogEntry> logEntries = new ArrayList<>();

        try {
            if (dataInputStream != null) {
                dataInputStream.close();
            }
            if (fileInputStream != null) {
                fileInputStream.close();
            }

            if (!logFilePath.toFile().exists() || logFilePath.toFile().length() == 0) {
                return logEntries;
            }

            fileInputStream = new FileInputStream(logFilePath.toFile());
            dataInputStream = new DataInputStream(new BufferedInputStream(fileInputStream));

            while (dataInputStream.available() > 0) {
                LogEntry entry = readLogEntry();
                if (entry != null) {
                    logEntries.add(entry);
                } else {
                    break;
                }
            }
        } catch (IOException e) {
            System.err.println("Error reading WAL file: " + e.getMessage());
        }
        return logEntries;
    }

}







