package dev.essence.core;

import dev.essence.core.api.NoLoanPermittedException;
import dev.essence.core.api.UserDoesNotExistException;
import dev.essence.core.commands.IEssenceCommand;
import dev.essence.core.commands.NoChargeException;
import dev.essence.core.economy.vault.VaultEconomyProvider;
import dev.essence.legacy.api.Economy;
import dev.essence.legacy.api.MaxMoneyException;
import org.bukkit.command.CommandSender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Set;
import java.util.UUID;

public class EconomyTest {
    private static final String NPCNAME = "npc1";
    private static final String PLAYERNAME = "testPlayer1";
    private static final String PLAYERNAME2 = "testPlayer2";
    private Essence ess;
    private ServerMock server;

    @BeforeEach
    void setUp() {
        server = MockBukkit.mock();
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);

        // Proactively create the userdata folder to prevent async task failures
        final File userdataFolder = new File(ess.getDataFolder(), "userdata");
        if (!userdataFolder.exists()) {
            userdataFolder.mkdirs();
        }

        server.addPlayer(PLAYERNAME);
        server.addPlayer(PLAYERNAME2);
    }

    @AfterEach
    void tearDown() {
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
    }

    // only one big test, since we use static instances
    /**
     * An NPC account whose file the disk refuses has not been created. {@code VaultEconomyProvider#createPlayerAccount}
     * wrote the NPC's file through a queued save that only logs a refusal, then returned true and cached the player, so
     * Vault handed the caller an account that the next start did not have: money paid to that NPC vanished with it.
     *
     * <p>The refusal is real rather than stubbed: the plugin's userdata folder is made read-only, so no writer can
     * create the file this account needs.</p>
     */
    @Test
    public void anNpcAccountTheFileRefusesIsNotCreated() throws Exception {
        final UUID npcId = UUID.nameUUIDFromBytes("NPC:vaultRefused".getBytes(StandardCharsets.UTF_8));
        Assertions.assertEquals(3, npcId.version(),
                "the fixture has to use a name-based UUID, which is what VaultEconomyProvider treats as an NPC");
        final OfflinePlayerStub npc = new OfflinePlayerStub(npcId, this.server);
        npc.setName("vaultRefused");
        final VaultEconomyProvider provider = new VaultEconomyProvider(this.ess);

        final File folder = new File(this.ess.getDataFolder(), "userdata");
        final Set<PosixFilePermission> original = Files.getPosixFilePermissions(folder.toPath());
        try {
            Files.setPosixFilePermissions(folder.toPath(), PosixFilePermissions.fromString("r-xr-xr-x"));
            Assertions.assertFalse(provider.createPlayerAccount((org.bukkit.OfflinePlayer) npc),
                    "createPlayerAccount returned true for an NPC whose file the disk refused, so Vault believes the "
                            + "account exists");
        } finally {
            Files.setPosixFilePermissions(folder.toPath(), original);
        }

        Assertions.assertFalse(provider.hasAccount((org.bukkit.OfflinePlayer) npc),
                "the NPC was cached for an account the file never held, so the next start has a player name the economy "
                        + "answers for and no balance behind it");
    }

    @Test
    public void testEconomy() {
        // test NPC
        Assertions.assertFalse(Economy.playerExists(NPCNAME), "NPC does not exists");
        Assertions.assertTrue(Economy.createNPC(NPCNAME), "Create NPC");
        Assertions.assertTrue(Economy.playerExists(NPCNAME), "NPC exists");
        Assertions.assertNotNull(ess.getOfflineUser(NPCNAME), "NPC can be accessed");
        try {
            Economy.removeNPC(NPCNAME);
        } catch (final UserDoesNotExistException ex) {
            Assertions.fail(ex.getMessage());
        }
        Assertions.assertFalse(Economy.playerExists(NPCNAME), "NPC can be removed");

        //test Math
        try {

            Assertions.assertTrue(Economy.playerExists(PLAYERNAME), "Player exists");
            Economy.resetBalance(PLAYERNAME);
            Assertions.assertEquals(0.0, Economy.getMoney(PLAYERNAME), 0, "Player has no money");
            Economy.add(PLAYERNAME, 10.0);
            Assertions.assertEquals(10.0, Economy.getMoney(PLAYERNAME), 0, "Add money");
            Economy.subtract(PLAYERNAME, 5.0);
            Assertions.assertEquals(5.0, Economy.getMoney(PLAYERNAME), 0, "Subtract money");
            Economy.multiply(PLAYERNAME, 2.0);
            Assertions.assertEquals(10.0, Economy.getMoney(PLAYERNAME), 0, "Multiply money");
            Economy.divide(PLAYERNAME, 2.0);
            Assertions.assertEquals(5.0, Economy.getMoney(PLAYERNAME), 0, "Divide money");
            Economy.setMoney(PLAYERNAME, 10.0);
            Assertions.assertEquals(10.0, Economy.getMoney(PLAYERNAME), 0, "Set money");
        } catch (final NoLoanPermittedException | UserDoesNotExistException | MaxMoneyException ex) {
            Assertions.fail(ex.getMessage());
        }

        //test Format
        Assertions.assertEquals("$1,000", Economy.format(1000.0), "Format $1,000");
        Assertions.assertEquals("$10", Economy.format(10.0), "Format $10");
        Assertions.assertEquals("$10.10", Economy.format(10.10), "Format $10.10");
        Assertions.assertEquals("$10.10", Economy.format(10.1000001), "Format $10.10");
        Assertions.assertEquals("$10.10", Economy.format(10.1099999), "Format $10.10");

        //test Exceptions
        try {
            Assertions.assertTrue(Economy.playerExists(PLAYERNAME), "Player exists");
            Economy.resetBalance(PLAYERNAME);
            Assertions.assertEquals(0.0, Economy.getMoney(PLAYERNAME), 0, "Reset balance");
            Economy.subtract(PLAYERNAME, 5.0);
            Assertions.fail("Did not throw exception");
        } catch (final NoLoanPermittedException | MaxMoneyException ignored) {
        } catch (final UserDoesNotExistException ex) {
            Assertions.fail(ex.getMessage());
        }

        try {
            Economy.resetBalance("UnknownPlayer");
            Assertions.fail("Did not throw exception");
        } catch (final NoLoanPermittedException | MaxMoneyException ex) {
            Assertions.fail(ex.getMessage());
        } catch (final UserDoesNotExistException ignored) {
        }
    }

    private void runCommand(final String command, final User user, final String args) throws Exception {
        runCommand(command, user, args.split("\\s+"));
    }

    private void runCommand(final String command, final User user, final String[] args) throws Exception {
        final IEssenceCommand cmd;

        try {
            cmd = (IEssenceCommand) Essence.class.getClassLoader()
                .loadClass("dev.essence.core.commands.Command" + command).newInstance();
            cmd.setEssence(ess);
            cmd.run(server, user, command, null, args);
        } catch (final NoChargeException ignored) {
        }

    }

    private void runConsoleCommand(final String command, final String args) throws Exception {
        runConsoleCommand(command, args.split("\\s+"));
    }

    private void runConsoleCommand(final String command, final String[] args) throws Exception {
        final IEssenceCommand cmd;

        final CommandSender sender = server.getConsoleSender();

        try {
            cmd = (IEssenceCommand) Essence.class.getClassLoader()
                .loadClass("dev.essence.core.commands.Command" + command).newInstance();
            cmd.setEssence(ess);
            cmd.run(server, new CommandSource(ess, sender), command, null, args);
        } catch (final NoChargeException ignored) {
        }
    }

    @Test
    public void testNegativePayCommand() {
        final User user1 = ess.getUser(PLAYERNAME);
        try {
            runCommand("pay", user1, PLAYERNAME2 + " -123");
        } catch (final Exception e) {
            Assertions.assertEquals(ess.getAdventureFacet().miniToLegacy(I18n.tlLiteral("payMustBePositive")), e.getMessage());
        }
    }
}
