package dev.essence.core.commands;

import dev.essence.core.Essence;
import dev.essence.core.User;
import org.bukkit.Location;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockbukkit.mockbukkit.world.WorldMock;

import java.lang.reflect.Field;
import java.util.Map;

/**
 * TEMPORARY probe, not for commit: reports the concrete class of the map a loaded user's homes live in, which is the
 * map a save iterates off-thread.
 */
public class HomeFlakeProbe {

    @Test
    public void reportTheConcreteHomesMap() throws Exception {
        final ServerMock server = MockBukkit.mock();
        final WorldMock world = server.addSimpleWorld("probeWorld");
        Essence.TESTING = true;
        final Essence ess = MockBukkit.load(Essence.class);
        final PlayerMock player = server.addPlayer("Probe");
        final User user = ess.getUser(player);
        user.setHome("first", new Location(world, 0.5, 64.0, 4.5));
        System.out.println("PROBE fresh holder homes map = " + homesMap(user).getClass().getName());
        user.reloadConfig();
        final Map<?, ?> reloaded = homesMap(user);
        System.out.println("PROBE reloaded holder homes map = " + reloaded.getClass().getName()
                + " (entries " + reloaded.size() + ")");
        System.out.println("PROBE powertools map = " + mapClass(user, "powertools"));
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    private static Map<?, ?> homesMap(final User user) throws Exception {
        final Field holder = holderOf(user);
        final Object value = holder.get(user);
        final Field homes = value.getClass().getDeclaredField("homes");
        homes.setAccessible(true);
        final Object map = homes.get(value);
        return (Map<?, ?>) map;
    }

    private static String mapClass(final User user, final String name) throws Exception {
        final Object holder = holderOf(user).get(user);
        final Field field = holder.getClass().getDeclaredField(name);
        field.setAccessible(true);
        final Object value = field.get(holder);
        return value == null ? "null" : value.getClass().getName();
    }

    private static Field holderOf(final User user) throws Exception {
        final Field holder = dev.essence.core.UserData.class.getDeclaredField("holder");
        holder.setAccessible(true);
        return holder;
    }
}
