package mw.namenode.log;

import mw.namenode.dto.CommitMetadataRequestDTO;

import java.util.UUID;

public record LogData(String fileName , UUID leaseId , CommitMetadataRequestDTO commitData, long ReplicationFactor) {
}
