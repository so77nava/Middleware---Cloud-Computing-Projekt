package mw.namenode.dto;

import java.util.List;
import java.util.UUID;

/**
 * Data Transfer Object for block allocation response.
 * Used in the allocate block endpoint (POST /namenode/{filename}/alloc)
 */
public record BlockAllocationDTO(UUID blockId, List<String> locations) {
}

