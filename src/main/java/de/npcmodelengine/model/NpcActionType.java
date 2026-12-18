package de.npcmodelengine.model;

import java.util.Locale;
import java.util.Optional;

public enum NpcActionType {
    SERVER,
    PLAYER,
    CONSOLE;

    public static Optional<NpcActionType> parse(String input) {
        if (input == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(valueOf(input.toUpperCase(Locale.ROOT)));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }
}
