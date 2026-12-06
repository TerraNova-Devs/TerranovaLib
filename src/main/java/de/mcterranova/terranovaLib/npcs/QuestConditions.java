package de.mcterranova.terranovaLib.npcs;

import org.betonquest.betonquest.api.QuestException;
import org.betonquest.betonquest.api.BetonQuestApi;
import org.betonquest.betonquest.api.BetonQuestApiService;
import org.betonquest.betonquest.api.identifier.ConditionIdentifier;
import org.betonquest.betonquest.api.identifier.IdentifierFactory;
import org.betonquest.betonquest.api.profile.ProfileProvider;
import org.betonquest.betonquest.api.service.condition.ConditionManager;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiPredicate;
import java.util.logging.Logger;

/**
 * Tests the BetonQuest conditions of quest markers, using only BetonQuest's public API. The only class of
 * the markers that names BetonQuest, so servers without it never load BetonQuest's classes.
 */
final class QuestConditions implements BiPredicate<Player, String> {

    private final ConditionManager manager;

    private final ProfileProvider profiles;

    private final IdentifierFactory<ConditionIdentifier> factory;

    private final Logger log;

    // a condition that does not parse is reported once and stays false until the next /tnpc reload
    private final Map<String, Optional<ConditionIdentifier>> ids = new HashMap<>();

    /** Lets the markers test BetonQuest conditions; only called once BetonQuest runs. */
    static void attach(final Plugin plugin, final QuestMarkers markers) {
        final QuestConditions conditions;
        try {
            conditions = new QuestConditions(plugin);
        } catch (final QuestException e) {
            throw new IllegalStateException("BetonQuest has no condition identifiers", e);
        }
        markers.useConditions(conditions, conditions::forget);
    }

    private QuestConditions(final Plugin plugin) throws QuestException {
        final BetonQuestApi api = BetonQuestApiService.get()
                .orElseThrow(() -> new IllegalStateException("BetonQuest offers no API"))
                .api(plugin);
        this.manager = api.conditions().manager();
        this.profiles = api.profiles();
        this.factory = api.identifiers().getFactory(ConditionIdentifier.class);
        this.log = plugin.getLogger();
    }

    @Override
    public boolean test(final Player player, final String condition) {
        final Optional<ConditionIdentifier> id = ids.computeIfAbsent(condition, this::parse);
        if (id.isEmpty()) {
            return false;
        }
        try {
            return manager.test(profiles.getProfile(player), id.get());
        } catch (final RuntimeException e) {
            // e.g. its package was removed; report once, like a condition that does not parse
            log.warning("Quest marker condition '" + condition + "' failed: " + e.getMessage());
            ids.put(condition, Optional.empty());
            return false;
        }
    }

    void forget() {
        ids.clear();
    }

    private Optional<ConditionIdentifier> parse(final String condition) {
        try {
            // no package of our own: conditions are written in full, package>condition
            return Optional.of(factory.parseIdentifier(null, condition));
        } catch (final QuestException e) {
            log.warning("Quest marker condition '" + condition + "': " + e.getMessage());
            return Optional.empty();
        }
    }
}
