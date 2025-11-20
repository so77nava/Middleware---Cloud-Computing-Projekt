package mw.namenode.dto;

import java.time.Instant;

/**
 * Data Transfer Object for file summary information.
 * Used in the list files endpoint (GET /namenode)
 */
public record FileSummaryDTO(String name, long size , Instant dateCreated , Instant lastModified) {
}

