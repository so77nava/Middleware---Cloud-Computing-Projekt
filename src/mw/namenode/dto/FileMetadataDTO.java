package mw.namenode.dto;

import java.util.List;

/**
 * Data Transfer Object for complete file metadata.
 * Used in the get file metadata endpoint (GET /namenode/{filename})
 */
public record FileMetadataDTO(String name, long size, List<BlockLocationDTO> blocks) {
}

