package de.mcterranova.terranovaLib.npcs;

import net.citizensnpcs.api.npc.NPC;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.phys.Vec3;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.craftbukkit.CraftWorld;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.craftbukkit.entity.CraftTextDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiPredicate;
import java.util.logging.Level;

/**
 * "!" and "?" over NPCs, each player sees only the markers whose BetonQuest condition holds for them.
 * <p>
 * The marker is a text display that exists only on the player's client: it is sent as packets, nothing is
 * spawned in the world. Which NPC has which marker is written in its definition ({@link QuestMarker}),
 * what a marker shows under quest-markers in config.yml. Without any marker in a definition nothing runs:
 * no timer, no packets.
 */
final class QuestMarkers implements Listener {

    // once a second: quest states change on talking to an NPC, a second later is soon enough
    private static final long PERIOD = 20;

    private record Shown(int entityId, Component text, double x, double y, double z) {
    }

    private final JavaPlugin plugin;

    private final NpcReconciler npcs;

    private Map<String, List<QuestMarker>> markers = Map.of();

    private final Map<UUID, Map<String, Shown>> shown = new HashMap<>();

    private final Map<String, Optional<Component>> texts = new HashMap<>();

    private final Set<String> warned = new HashSet<>();

    @Nullable
    private BiPredicate<Player, String> conditions;

    @Nullable
    private Runnable forgetConditions;

    @Nullable
    private BukkitTask task;

    private double range;

    private double height;

    private float scale;

    QuestMarkers(final JavaPlugin plugin, final NpcReconciler npcs) {
        this.plugin = plugin;
        this.npcs = npcs;
    }

    /** Called once BetonQuest runs; until then markers stay hidden. */
    void useConditions(final BiPredicate<Player, String> test, final Runnable forget) {
        this.conditions = test;
        this.forgetConditions = forget;
    }

    /** Takes the markers of freshly loaded definitions and the settings from config.yml. */
    void update(final List<NpcDefinition> definitions) {
        final Map<String, List<QuestMarker>> next = new HashMap<>();
        definitions.stream().filter(definition -> !definition.markers().isEmpty())
                .forEach(definition -> next.put(definition.id(), definition.markers()));
        markers = next;
        texts.clear();
        warned.clear();
        if (forgetConditions != null) {
            forgetConditions.run();
        }
        final ConfigurationSection config = plugin.getConfig();
        range = config.getDouble("quest-markers.range", 32);
        height = config.getDouble("quest-markers.height", 0.6);
        scale = (float) config.getDouble("quest-markers.scale", 2);
        if (next.isEmpty()) {
            stop();
        } else if (task == null) {
            task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, PERIOD, PERIOD);
        }
    }

    @EventHandler
    public void onQuit(final PlayerQuitEvent event) {
        shown.remove(event.getPlayer().getUniqueId());
    }

    // the client drops every entity on a world change or respawn; the next round sends the markers again
    @EventHandler
    public void onChangedWorld(final PlayerChangedWorldEvent event) {
        shown.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onRespawn(final PlayerRespawnEvent event) {
        shown.remove(event.getPlayer().getUniqueId());
    }

    private void tick() {
        if (conditions == null) {
            warnOnce("Quest markers need BetonQuest for their conditions; they stay hidden.");
            return;
        }
        try {
            for (final Player player : Bukkit.getOnlinePlayers()) {
                update(player, conditions);
            }
        } catch (final Exception | LinkageError e) {
            // e.g. a Paper update that changed the packets: report once, not every second
            plugin.getLogger().log(Level.SEVERE, "Quest markers stay off", e);
            stop();
        }
    }

    private void update(final Player player, final BiPredicate<Player, String> test) {
        final Map<String, Shown> mine = shown.computeIfAbsent(player.getUniqueId(), uuid -> new HashMap<>());
        final Set<String> wanted = new HashSet<>();
        for (final Map.Entry<String, List<QuestMarker>> entry : markers.entrySet()) {
            final NPC npc = npcs.get(entry.getKey());
            final Entity entity = npc == null ? null : npc.getEntity();
            if (entity == null || entity.getWorld() != player.getWorld()
                    || entity.getLocation().distanceSquared(player.getLocation()) > range * range) {
                continue;
            }
            final QuestMarker.Choice choice = QuestMarker.choose(entry.getValue(), condition -> test.test(player, condition));
            final Component text = choice == null ? null : text(choice);
            if (text == null) {
                continue;
            }
            wanted.add(entry.getKey());
            final Location at = entity.getLocation().add(0, entity.getHeight() + height, 0);
            final Shown old = mine.get(entry.getKey());
            if (old != null && old.text().equals(text) && at.distanceSquared(new Location(at.getWorld(), old.x(), old.y(), old.z())) < 0.01) {
                continue;
            }
            if (old != null) {
                connection(player).send(new ClientboundRemoveEntitiesPacket(old.entityId()));
            }
            mine.put(entry.getKey(), show(player, text, at));
        }
        mine.entrySet().removeIf(entry -> {
            if (wanted.contains(entry.getKey())) {
                return false;
            }
            connection(player).send(new ClientboundRemoveEntitiesPacket(entry.getValue().entityId()));
            return true;
        });
    }

    private Shown show(final Player player, final Component text, final Location at) {
        // a text display that is never added to the world, only used to fill the packets
        final net.minecraft.world.entity.Display.TextDisplay display = new net.minecraft.world.entity.Display.TextDisplay(
                net.minecraft.world.entity.EntityTypes.TEXT_DISPLAY, ((CraftWorld) at.getWorld()).getHandle());
        final CraftTextDisplay view = new CraftTextDisplay((CraftServer) Bukkit.getServer(), display);
        view.text(text);
        view.setBillboard(Display.Billboard.CENTER);
        view.setBackgroundColor(Color.fromARGB(0));
        view.setShadowed(true);
        // full light, so the marker is as readable at night as by day
        view.setBrightness(new Display.Brightness(15, 15));
        view.setTransformation(new Transformation(new Vector3f(), new AxisAngle4f(), new Vector3f(scale), new AxisAngle4f()));
        final ServerGamePacketListenerImpl connection = connection(player);
        connection.send(new ClientboundAddEntityPacket(display.getId(), display.getUUID(), at.getX(), at.getY(), at.getZ(),
                0, 0, net.minecraft.world.entity.EntityTypes.TEXT_DISPLAY, 0, Vec3.ZERO, 0));
        final List<SynchedEntityData.DataValue<?>> data = display.getEntityData().getNonDefaultValues();
        if (data != null) {
            connection.send(new ClientboundSetEntityDataPacket(display.getId(), data));
        }
        return new Shown(display.getId(), text, at.getX(), at.getY(), at.getZ());
    }

    /** What a marker shows: quest-markers.types.&lt;type&gt;.&lt;state&gt; in config.yml, MiniMessage. */
    @Nullable
    private Component text(final QuestMarker.Choice choice) {
        final String key = "quest-markers.types." + choice.type() + "." + choice.state();
        return texts.computeIfAbsent(key, path -> {
            final String value = plugin.getConfig().getString(path);
            if (value == null) {
                warnOnce("No " + path + " in config.yml; that marker stays hidden.");
                return Optional.empty();
            }
            return Optional.of(MiniMessage.miniMessage().deserialize(value));
        }).orElse(null);
    }

    private void stop() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        shown.forEach((uuid, mine) -> {
            final Player player = Bukkit.getPlayer(uuid);
            if (player != null && !mine.isEmpty()) {
                connection(player).send(new ClientboundRemoveEntitiesPacket(
                        mine.values().stream().mapToInt(Shown::entityId).toArray()));
            }
        });
        shown.clear();
    }

    private void warnOnce(final String message) {
        if (warned.add(message)) {
            plugin.getLogger().warning(message);
        }
    }

    private static ServerGamePacketListenerImpl connection(final Player player) {
        return ((CraftPlayer) player).getHandle().connection;
    }
}
