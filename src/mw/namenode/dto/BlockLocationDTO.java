package mw.namenode.dto;

import java.util.List;
import java.util.UUID;

/**
 * Data Transfer Object for block location information.
 * Represents where a specific block is stored.
 */
public record BlockLocationDTO(UUID blockId, List<String> locations) {
}

