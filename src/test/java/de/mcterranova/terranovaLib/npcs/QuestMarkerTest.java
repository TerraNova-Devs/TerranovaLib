package de.mcterranova.terranovaLib.npcs;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuestMarkerTest {

    private static NpcDefinition parse(final String yaml) throws InvalidConfigurationException {
        final YamlConfiguration config = new YamlConfiguration();
        config.loadFromString("location: \"1;2;3;world\"\n" + yaml);
        return NpcDefinition.parse("friedolin", config);
    }

    @Test
    void readsMarkersFromTheDefinition() throws InvalidConfigurationException {
        assertTrue(parse("").markers().isEmpty());
        final List<QuestMarker> markers = parse("""
                quest-markers:
                  - type: side
                    new: willkommen>canStart
                    done: willkommen>readyToReturn
                  - type: main
                    done: hauptquest>kapitel1
                """).markers();
        assertEquals(List.of(new QuestMarker("side", "willkommen>canStart", "willkommen>readyToReturn"),
                new QuestMarker("main", null, "hauptquest>kapitel1")), markers);
        assertThrows(IllegalArgumentException.class, () -> parse("quest-markers:\n  - new: a>b"));
        assertThrows(IllegalArgumentException.class, () -> parse("quest-markers:\n  - type: side"));
    }

    @Test
    void aQuestToHandInComesFirstThenTheListOrder() {
        final List<QuestMarker> markers = List.of(
                new QuestMarker("side", "p>sideNew", "p>sideDone"),
                new QuestMarker("main", "p>mainNew", "p>mainDone"));
        assertNull(QuestMarker.choose(markers, Set.<String>of()::contains));
        assertEquals(new QuestMarker.Choice("side", "new"), QuestMarker.choose(markers, Set.of("p>sideNew", "p>mainNew")::contains));
        assertEquals(new QuestMarker.Choice("main", "done"), QuestMarker.choose(markers, Set.of("p>sideNew", "p>mainDone")::contains));
    }
}
