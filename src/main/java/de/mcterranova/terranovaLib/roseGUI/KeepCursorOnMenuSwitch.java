package de.mcterranova.terranovaLib.roseGUI;

import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPipeline;
import io.netty.channel.ChannelPromise;
import net.minecraft.network.protocol.game.ClientboundContainerClosePacket;
import net.minecraft.network.protocol.game.ClientboundOpenScreenPacket;
import org.bukkit.Bukkit;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.entity.Player;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.concurrent.TimeUnit;

/**
 * Keeps the mouse cursor where it is when one menu replaces another, e.g. a tab switch in the quest book.
 * <p>
 * Why the close packet is dropped: BetonQuest menus (and every plugin that calls {@code closeInventory()}
 * before {@code openInventory()}) close the old menu before opening the next, so the client gets a close
 * packet and right after it an open packet. On the close the client returns to the game and grabs the
 * mouse, which puts the cursor in the middle of the window; the open then releases it there. In the quest
 * book the middle is the "Schließen" button, so every tab switch left the cursor on "Schließen". Without the
 * close packet the client swaps one screen for the next and the cursor stays where it was clicked.
 * <p>
 * Only the client skips the step back into the game: on the server the old menu is closed as before
 * (close event, BetonQuest's close actions). Paper's own {@code openInventory()} over an open menu sends no
 * close packet either. A close without an open right after it goes out unchanged, at most {@link #WAIT_MS}
 * later.
 */
public final class KeepCursorOnMenuSwitch extends ChannelOutboundHandlerAdapter {

    private static final String NAME = "terranova_keep_cursor";
    // a menu switch sends close and open in the same tick; this long a close waits for the open
    static final long WAIT_MS = 50;

    // only touched on the channel's event loop
    private Object heldClose;
    private ChannelPromise heldPromise;

    public static void enable(JavaPlugin plugin) {
        Bukkit.getOnlinePlayers().forEach(KeepCursorOnMenuSwitch::install);
        Bukkit.getPluginManager().registerEvent(PlayerJoinEvent.class, new Listener() {}, EventPriority.MONITOR,
                (listener, event) -> install(((PlayerJoinEvent) event).getPlayer()), plugin);
    }

    private static void install(Player player) {
        ChannelPipeline pipeline = ((CraftPlayer) player).getHandle().connection.connection.channel.pipeline();
        // a handler left from before a reload would hold packets twice
        if (pipeline.get(NAME) != null) {
            pipeline.remove(NAME);
        }
        // before Minecraft's own handler: outbound packets pass here before they are encoded
        pipeline.addBefore("packet_handler", NAME, new KeepCursorOnMenuSwitch());
    }

    @Override
    public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) {
        if (msg instanceof ClientboundContainerClosePacket) {
            release(ctx);
            heldClose = msg;
            heldPromise = promise;
            ctx.executor().schedule(() -> {
                if (heldClose == msg) {
                    release(ctx);
                    ctx.flush();
                }
            }, WAIT_MS, TimeUnit.MILLISECONDS);
            return;
        }
        if (msg instanceof ClientboundOpenScreenPacket && heldClose != null) {
            // the menu switch: drop the close, see the class comment
            heldPromise.trySuccess();
            heldClose = null;
            heldPromise = null;
        } else {
            release(ctx);
        }
        ctx.write(msg, promise);
    }

    private void release(ChannelHandlerContext ctx) {
        if (heldClose == null) {
            return;
        }
        Object close = heldClose;
        ChannelPromise promise = heldPromise;
        heldClose = null;
        heldPromise = null;
        ctx.write(close, promise);
    }
}
