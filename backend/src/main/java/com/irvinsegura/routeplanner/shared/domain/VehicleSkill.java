package com.irvinsegura.routeplanner.shared.domain;

import java.text.Normalizer;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;

/**
 * What a vehicle can do that some stops require: a vehicle serves a stop only if it has every skill the stop needs.
 */
public enum VehicleSkill {
    /** Cold chain: dairy, ice cream, meat. */
    REFRIGERATED("REFRIGERACION"),
    /** A hydraulic lift for heavy loads where there is no ramp. */
    LIFTGATE("RAMPA"),
    /** Small enough for narrow streets, markets and low entrances. */
    SMALL_ACCESS("ACCESO_CHICO");

    private final String spanishName;

    VehicleSkill(String spanishName) {
        this.spanishName = spanishName;
    }

    /**
     * Parses a list such as {@code REFRIGERATED, liftgate} or the Spanish {@code refrigeración rampa}.
     *
     * @throws InvalidSkillException for an unknown name
     */
    public static Set<VehicleSkill> parseList(String text) {
        Set<VehicleSkill> skills = EnumSet.noneOf(VehicleSkill.class);
        if (text == null || text.isBlank()) {
            return skills;
        }
        for (String part : text.split("[\\s,;|]+")) {
            if (!part.isBlank()) {
                skills.add(parse(part));
            }
        }
        return skills;
    }

    public static VehicleSkill parse(String name) {
        String normalized = Normalizer.normalize(name.strip(), Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .replace('-', '_')
                .toUpperCase(Locale.ROOT);
        for (VehicleSkill skill : values()) {
            if (skill.name().equals(normalized) || skill.spanishName.equals(normalized)) {
                return skill;
            }
        }
        throw new InvalidSkillException(name);
    }

    public static class InvalidSkillException extends DomainException {

        public InvalidSkillException(String name) {
            super("INVALID_SKILL", "Unknown skill '%s': use REFRIGERATED, LIFTGATE or SMALL_ACCESS".formatted(name));
        }
    }
}
