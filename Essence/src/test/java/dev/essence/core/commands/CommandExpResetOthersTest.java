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

import dev.essence.core.Essence;
import dev.essence.core.I18n;
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import dev.essence.core.craftbukkit.SetExpFix;
import dev.essence.legacy.api.TranslatableException;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Covers {@code /exp reset <player>} without {@code essence.exp.reset.others}: the named-player form fell through to the
 * sender, so the moderator who meant to wipe a rulebreaker's levels zeroed their own instead and was told the reset
 * succeeded. It is the same shape as {@code /getpos} and {@code /tpr}, but it destroys a value rather than printing a
 * wrong one.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class CommandExpResetOthersTest {

    private ServerMock server;
    private Essence ess;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.server.addSimpleWorld("expResetWorld");
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    /**
     * The whole defect: {@code essence.exp.reset} is held, {@code essence.exp.reset.others} is not, and the second
     * argument names a player. The command must refuse rather than reset the sender's own experience.
     */
    @Test
    public void aNamedPlayerIsRefusedWithoutTheOthersNode() throws Exception {
        final PlayerMock sender = this.server.addPlayer("expResetSender");
        final User user = this.ess.getUser(sender);
        final PlayerMock target = this.server.addPlayer("expResetTarget");
        this.ess.getUser(target);

        SetExpFix.setTotalExperience(sender, 1000);
        final int senderExpBefore = SetExpFix.getTotalExperience(sender);
        SetExpFix.setTotalExperience(target, 500);
        final int targetExpBefore = SetExpFix.getTotalExperience(target);

        sender.addAttachment(this.ess, "essence.exp.reset", true);
        this.drain(sender);

        final Commandexp command = new Commandexp();
        command.setEssence(this.ess);

        // The reset node has to be grantable, and Essence.TESTING makes isAuthorized answer false for every node, so the
        // permission gate in front of the RESET branch can only be passed with TESTING cleared.
        Essence.TESTING = false;
        try {
            final TranslatableException thrown = assertThrows(TranslatableException.class,
                    () -> command.run(this.server, user, "exp", new String[]{"reset", "expResetTarget"}),
                    "/exp reset Somebody without essence.exp.reset.others fell through to the sender and zeroed their own "
                            + "experience while naming the player who was the point of the command");

            assertEquals(this.expected("noPerm", "essence.exp.reset.others"), plain(thrown.getMessage()));
            assertEquals(senderExpBefore, SetExpFix.getTotalExperience(sender),
                    "/exp reset without the others node changed the sender's own experience, so a moderator trying to "
                            + "reset a rulebreaker's levels loses their own");
            assertEquals(targetExpBefore, SetExpFix.getTotalExperience(target),
                    "/exp reset refused the named player but still touched the target's experience");
            assertNull(sender.nextMessage(),
                    "the refused /exp reset still announced a reset, and the reset it announced was the sender's own");
        } finally {
            Essence.TESTING = true;
        }
    }

    /** The control: with both nodes the named player is reset and the sender keeps their own experience. */
    @Test
    public void aNamedPlayerIsResetWithTheOthersNode() throws Exception {
        final PlayerMock sender = this.server.addPlayer("expResetSender2");
        final User user = this.ess.getUser(sender);
        final PlayerMock target = this.server.addPlayer("expResetTarget2");
        this.ess.getUser(target);

        SetExpFix.setTotalExperience(sender, 1000);
        final int senderExpBefore = SetExpFix.getTotalExperience(sender);
        SetExpFix.setTotalExperience(target, 500);

        sender.addAttachment(this.ess, "essence.exp.reset", true);
        sender.addAttachment(this.ess, "essence.exp.reset.others", true);
        this.drain(sender);

        final Commandexp command = new Commandexp();
        command.setEssence(this.ess);

        Essence.TESTING = false;
        try {
            command.run(this.server, user, "exp", new String[]{"reset", "expResetTarget2"});

            assertEquals(0, SetExpFix.getTotalExperience(target),
                    "/exp reset with essence.exp.reset.others no longer resets the named player");
            assertEquals(senderExpBefore, SetExpFix.getTotalExperience(sender),
                    "/exp reset reset the sender's own experience even though a named player was reset");
        } finally {
            Essence.TESTING = true;
        }
    }

    /**
     * {@code /exp reset <player> <amount>} names an account the reset never touches, and the operator who typed it loses
     * their own levels: the shape is not one the command accepts, so it has to be refused rather than fall through.
     */
    @Test
    public void aResetCarryingAnAmountIsRefusedRatherThanResettingTheSender() throws Exception {
        final PlayerMock sender = this.server.addPlayer("expResetAmountSender");
        final User user = this.ess.getUser(sender);
        final PlayerMock target = this.server.addPlayer("expResetAmountTarget");
        this.ess.getUser(target);

        SetExpFix.setTotalExperience(sender, 1000);
        final int senderExpBefore = SetExpFix.getTotalExperience(sender);
        SetExpFix.setTotalExperience(target, 500);
        final int targetExpBefore = SetExpFix.getTotalExperience(target);

        sender.addAttachment(this.ess, "essence.exp.reset", true);
        sender.addAttachment(this.ess, "essence.exp.reset.others", true);
        this.drain(sender);

        final Commandexp command = new Commandexp();
        command.setEssence(this.ess);

        Essence.TESTING = false;
        try {
            assertThrows(NotEnoughArgumentsException.class,
                    () -> command.run(this.server, user, "exp", new String[]{"reset", target.getName(), "5000"}),
                    "/exp reset " + target.getName() + " 5000 was accepted: the reset named a player and the account "
                            + "it wiped was the sender's own, which is the fall-through the refused form must not reach");
            assertEquals(senderExpBefore, SetExpFix.getTotalExperience(sender),
                    "/exp reset " + target.getName() + " 5000 left the sender's own experience at "
                            + SetExpFix.getTotalExperience(sender) + " rather than " + senderExpBefore + ": the reset "
                            + "the operator asked for named another account");
            assertEquals(targetExpBefore, SetExpFix.getTotalExperience(target),
                    "/exp reset " + target.getName() + " 5000 touched the named player's experience even though the "
                            + "shape is refused");
            assertNull(sender.nextMessage(),
                    "the refused /exp reset still announced a reset, and the reset it announced was the sender's own");
        } finally {
            Essence.TESTING = true;
        }
    }

    /**
     * {@code /exp show <player> <extra>} printed the sender's own figure instead of refusing the argument it does not
     * read: the one thing an operator reading a figure must not get is a different account's number without a word.
     */
    @Test
    public void aShowCarryingAnExtraArgumentIsRefusedRatherThanShowingTheSender() throws Exception {
        final PlayerMock sender = this.server.addPlayer("expShowExtraSender");
        final User user = this.ess.getUser(sender);
        final PlayerMock target = this.server.addPlayer("expShowExtraTarget");
        this.ess.getUser(target);

        SetExpFix.setTotalExperience(sender, 1000);
        SetExpFix.setTotalExperience(target, 500);
        this.drain(sender);

        final Commandexp command = new Commandexp();
        command.setEssence(this.ess);

        assertThrows(NotEnoughArgumentsException.class,
                () -> command.run(this.server, user, "exp", new String[]{"show", target.getName(), "extra"}),
                "/exp show " + target.getName() + " extra was accepted: the figure printed was the sender's own, so "
                        + "the operator read a number about an account nobody asked for");
        assertNull(sender.nextMessage(),
                "the refused /exp show still printed a figure, and the figure was the sender's own");
    }

    /** The wording an admin reads for a translation key, rendered the way a sender renders it. */
    private String expected(final String key, final Object... args) {
        return plain(this.ess.getAdventureFacet().miniToLegacy(I18n.tlLiteral(key, args)));
    }

    /** The text without its colour codes, so a comparison covers wording rather than formatting. */
    private static String plain(final String text) {
        return text == null ? "" : text.replaceAll("\u00a7.", "");
    }

    private void drain(final PlayerMock player) {
        String message = player.nextMessage();
        while (message != null) {
            message = player.nextMessage();
        }
    }
}
