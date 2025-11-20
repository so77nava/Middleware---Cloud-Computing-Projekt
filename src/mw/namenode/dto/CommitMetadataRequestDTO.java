package mw.namenode.dto;

import java.util.List;
import java.util.UUID;

/**
 * Data Transfer Object for commit metadata request.
 * Used in the commit metadata endpoint (POST /namenode/{filename}/commit)
 */
public record CommitMetadataRequestDTO(UUID leaseId, long size, List<BlockLocationDTO> blocks) {
}

