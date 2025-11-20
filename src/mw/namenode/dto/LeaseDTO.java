package mw.namenode.dto;

import java.time.Instant;
import java.util.UUID;

/**
 * Data Transfer Object for lease information.
 * Used in acquire lease and renew lease endpoints.
 */
public record LeaseDTO(UUID leaseId, Instant expiresAt) {
}

