package dev.essence.core;

import dev.essence.legacy.api.MaxMoneyException;
import org.bukkit.Location;
import org.bukkit.World;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Userdata has to survive a write and a fresh read from disk. cleanup() saves with a
 * blocking write and drops the cached instance, so the next getUser() call reads the file
 * again instead of handing back the object that was just modified.
 */
public class StorageTest {
    private Essence ess;
    private ServerMock server;
    private World world;

    @BeforeEach
    public void setUp() {
        this.server = MockBukkit.mock();
        world = server.addSimpleWorld("testWorld");
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
    }

    @AfterEach
    public void tearDown() {
        MockBukkit.unmock();
    }

    @Test
    public void savedUserdataIsReadBackFromDisk() throws MaxMoneyException {
        final PlayerMock base = server.addPlayer("testPlayer1");
        User user = ess.getUser(base);
        user.setHome("home", new Location(world, 1, 2, 3));
        user.setMoney(new BigDecimal("123.45"));
        user.cleanup();

        user = ess.getUser(base);

        assertTrue(user.getHomes().contains("home"), "the home was lost on the way to disk");
        final Location home = user.getHome("home");
        assertNotNull(home, "the home came back without a location");
        assertEquals(world.getName(), home.getWorld().getName());
        assertEquals(1.0, home.getX(), 0.0);
        assertEquals(2.0, home.getY(), 0.0);
        assertEquals(3.0, home.getZ(), 0.0);
        assertEquals(0, user.getMoney().compareTo(new BigDecimal("123.45")), "the balance was lost on the way to disk");
    }

    @Test
    public void deletedHomeStaysDeleted() throws Exception {
        final PlayerMock base = server.addPlayer("testPlayer2");
        User user = ess.getUser(base);
        user.setHome("home", new Location(world, 4, 5, 6));
        user.cleanup();

        user = ess.getUser(base);
        user.delHome("home");
        user.cleanup();

        user = ess.getUser(base);
        assertFalse(user.getHomes().contains("home"), "the deleted home came back from disk");
    }
}
