package de.mcterranova.terranovaLib.npcs;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * One quest marker of an NPC, written in its definition:
 * <pre>
 * quest-markers:
 *   - type: side
 *     new: willkommen>canStart
 *     done: willkommen>readyToReturn
 * </pre>
 *
 * @param type          a type under quest-markers.types in config.yml, which says what the marker shows
 * @param newCondition  BetonQuest condition ({@code package>condition}): a quest waits here, "!"
 * @param doneCondition BetonQuest condition: a quest can be handed in here, "?"
 */
record QuestMarker(String type, @Nullable String newCondition, @Nullable String doneCondition) {

    /** Which marker a player sees: the text key {@code <type>.new} or {@code <type>.done}. */
    record Choice(String type, String state) {
    }

    static List<QuestMarker> parse(final String id, final List<Map<?, ?>> entries) {
        final List<QuestMarker> markers = new ArrayList<>();
        for (final Map<?, ?> entry : entries) {
            final String type = string(entry.get("type"));
            if (type == null || !NpcDefinition.ID.matcher(type).matches()) {
                throw new IllegalArgumentException("'" + id + "' has a quest marker without a type (a-z, 0-9, _ and -)");
            }
            final QuestMarker marker = new QuestMarker(type, string(entry.get("new")), string(entry.get("done")));
            if (marker.newCondition() == null && marker.doneCondition() == null) {
                throw new IllegalArgumentException("'" + id + "' has a " + type + " quest marker without new or done condition");
            }
            markers.add(marker);
        }
        return List.copyOf(markers);
    }

    /**
     * A quest to hand in comes before a new one; among equals the marker listed first wins.
     *
     * @param holds whether a condition holds for the player
     * @return the marker to show, or {@code null} for none
     */
    @Nullable
    static Choice choose(final List<QuestMarker> markers, final Predicate<String> holds) {
        for (final QuestMarker marker : markers) {
            if (marker.doneCondition() != null && holds.test(marker.doneCondition())) {
                return new Choice(marker.type(), "done");
            }
        }
        for (final QuestMarker marker : markers) {
            if (marker.newCondition() != null && holds.test(marker.newCondition())) {
                return new Choice(marker.type(), "new");
            }
        }
        return null;
    }

    @Nullable
    private static String string(@Nullable final Object value) {
        return value == null || value.toString().isBlank() ? null : value.toString().strip();
    }
}
