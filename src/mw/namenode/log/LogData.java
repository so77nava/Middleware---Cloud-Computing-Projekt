package mw.namenode.log;

import mw.namenode.dto.CommitMetadataRequestDTO;

import java.util.List;
import java.util.UUID;

public record LogData(String fileName , UUID leaseId , CommitMetadataRequestDTO commitData, long ReplicationFactor,
                      UUID createdId, Long epochMillis, List<String> dataNodeAddresses) {
}
