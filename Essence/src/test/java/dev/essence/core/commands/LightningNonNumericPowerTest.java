/*
 * Essence - a bukkit plugin
 * Copyright (C) 2026 Essence contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.LightningStrike;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockito.Mockito;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * {@code /lightning <player> <power>} parsed its power inside a try that swallowed the failure, so a word that is not
 * a number left {@code power = 5}: the strike landed with the default damage and the sender read the success line,
 * believing the figure they typed had been used.
 *
 * <p>A power the command cannot read is the command's own argument refusal: the answer is the usage line, no strike is
 * drawn and the target keeps their health.</p>
 */
public class LightningNonNumericPowerTest {

    private static ServerMock server;
    private static Essence ess;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
        server.addSimpleWorld("lightningPowerWorld");
    }

    @AfterAll
    public static void tearDown() {
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    /** A non-numeric power is refused with the usage and the target is not struck. */
    @Test
    public void aNonNumericPowerIsRefusedRatherThanStrikingWithTheDefault() throws Exception {
        final PlayerMock moderator = server.addPlayer("lightningPowerSender");
        final PlayerMock target = server.addPlayer("lightningPowerTarget");
        final World world = server.getWorld("lightningPowerWorld");
        // The mock world has no lightning: it throws on a strike, so the strike is scripted through a spy. Without it
        // the unfixed run died on the harness instead of on the answer this case is about.
        //noinspection ConstantConditions
        final World striking = Mockito.spy(world);
        final LightningStrike bolt = Mockito.mock(LightningStrike.class);
        Mockito.doReturn(bolt).when(striking).strikeLightningEffect(Mockito.any(Location.class));
        target.teleport(new Location(striking, 0.0, 64.0, 0.0));
        moderator.teleport(new Location(striking, 0.0, 64.0, 0.0));
        target.setHealth(20.0);
        moderator.addAttachment(ess, "essence.lightning.others", true);

        final Commandlightning command = new Commandlightning();
        command.setEssence(ess);
        final CommandSource sender = new CommandSource(ess, moderator);

        Essence.TESTING = false;
        try {
            assertThrows(NotEnoughArgumentsException.class,
                    () -> command.run(server, sender, "lightning", new String[] {target.getName(), "ten"}),
                    "/lightning " + target.getName() + " ten was accepted: the word was dropped and the strike landed "
                            + "with the default power while the sender read a success line, so the operator believes "
                            + "the figure they typed was the damage");
            assertEquals(20.0, target.getHealth(), 0.0,
                    "/lightning " + target.getName() + " ten struck the target anyway: the target reads "
                            + target.getHealth() + " health rather than 20");
        } finally {
            Essence.TESTING = true;
        }
    }
}
