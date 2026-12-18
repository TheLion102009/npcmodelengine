package de.npcmodelengine.model;

import java.util.Objects;

public record NpcAction(int position, NpcActionType type, String payload) {
    public NpcAction {
        if (position < 1) {
            throw new IllegalArgumentException("Action position must be positive.");
        }
        Objects.requireNonNull(type, "type");
        payload = Objects.requireNonNull(payload, "payload").trim();
        if (payload.isEmpty()) {
            throw new IllegalArgumentException("Action payload cannot be empty.");
        }
    }
}
