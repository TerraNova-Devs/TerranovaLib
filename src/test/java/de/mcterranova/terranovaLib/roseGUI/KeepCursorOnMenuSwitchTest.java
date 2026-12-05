package de.mcterranova.terranovaLib.roseGUI;

import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.network.protocol.game.ClientboundContainerClosePacket;
import net.minecraft.network.protocol.game.ClientboundOpenScreenPacket;
import org.junit.jupiter.api.Test;
import sun.misc.Unsafe;

import java.lang.reflect.Field;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class KeepCursorOnMenuSwitchTest {

    // the real constructor needs Minecraft's registries; the handler only looks at the class
    private static Object openScreen() throws Exception {
        Field field = Unsafe.class.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        return ((Unsafe) field.get(null)).allocateInstance(ClientboundOpenScreenPacket.class);
    }

    @Test
    void menuSwitchDropsTheClose() throws Exception {
        EmbeddedChannel channel = new EmbeddedChannel(new KeepCursorOnMenuSwitch());
        Object open = openScreen();
        channel.writeOutbound(new ClientboundContainerClosePacket(1), open);
        assertSame(open, channel.readOutbound());
        assertNull(channel.readOutbound());
    }

    @Test
    void closeWithoutOpenStillGoesOut() throws Exception {
        EmbeddedChannel channel = new EmbeddedChannel(new KeepCursorOnMenuSwitch());
        ClientboundContainerClosePacket close = new ClientboundContainerClosePacket(1);
        channel.writeOutbound(close);
        assertNull(channel.readOutbound(), "held for a moment");
        channel.advanceTimeBy(KeepCursorOnMenuSwitch.WAIT_MS, TimeUnit.MILLISECONDS);
        channel.runScheduledPendingTasks();
        assertSame(close, channel.readOutbound());

        // another packet in between: the close goes out first, in order
        ClientboundContainerClosePacket second = new ClientboundContainerClosePacket(2);
        channel.writeOutbound(second, "other");
        assertSame(second, channel.readOutbound());
        assertEquals("other", channel.readOutbound());
    }
}
