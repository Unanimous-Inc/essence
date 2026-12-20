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
package dev.essence.discordlink;

import dev.essence.api.v2.services.discord.InteractionChannel;
import dev.essence.api.v2.services.discord.InteractionEvent;
import dev.essence.api.v2.services.discord.InteractionMember;
import dev.essence.api.v2.services.discord.InteractionRole;
import dev.essence.core.IEssence;
import dev.essence.discordlink.commands.discord.LinkInteractionCommand;
import dev.essence.discordlink.commands.discord.UnlinkInteractionCommand;
import dev.essence.discordlink.rolesync.RoleSyncManager;
import org.bukkit.Server;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Pins what the Discord {@code /link} and {@code /unlink} interactions answer when the link store refused the write.
 *
 * <p>{@code AccountStorage#add} and {@code AccountStorage#remove} both answer an {@code UncheckedIOException} after
 * putting the row back when the accounts file could not be written. Both interactions read only the boolean — or, for
 * {@code /link}, the boolean {@code tryRegisterAccount} returns — so a refusal escaped {@code onCommand} and the
 * interaction was never answered at all: the bot user saw Discord's own "The application did not respond" while the
 * store had already restored the row the command believed it had written.</p>
 *
 * <p>The mirrors are pinned too: an accepted removal still answers {@code discordCommandUnlinkUnlinked}, an accepted
 * link still answers {@code discordCommandLinkLinked}, a member with no link still answers
 * {@code discordCommandUnlinkInvalidCode}, so a fix that answers the same sentence on every path fails here.</p>
 */
public class LinkStoreRefusedInteractionAnswerTest {

    private static final UUID PLAYER = UUID.fromString("b2f7c1d8-4e63-4a91-8f5d-1c0e7a9b3d42");
    private static final UUID OTHER_PLAYER = UUID.fromString("0d5a9e13-7c48-4b26-a0f1-8e3b6d2c94a7");
    private static final String LINKED_DISCORD = "444444444444444444";
    private static final String UNLINKED_DISCORD = "555555555555555555";
    private static final String SEEDED_DISCORD = "666666666666666666";

    @TempDir
    File dataFolder;

    private AccountStorage storage;
    private AccountLinkManager accounts;
    private final List<String> answers = new ArrayList<>();

    @BeforeEach
    public void openStore() throws Exception {
        final DiscordLink plugin = mock(DiscordLink.class);
        when(plugin.getDataFolder()).thenReturn(this.dataFolder);
        when(plugin.getLogger()).thenReturn(Logger.getLogger("link-store-refused-test"));
        final Server server = mock(Server.class);
        when(plugin.getServer()).thenReturn(server);
        when(server.isPrimaryThread()).thenReturn(false);
        when(plugin.getEss()).thenReturn(mock(IEssence.class));
        this.storage = new AccountStorage(plugin);
        this.accounts = new AccountLinkManager(plugin, this.storage, mock(RoleSyncManager.class));
    }

    @AfterEach
    public void closeStore() {
        this.storage.shutdown();
    }

    @Test
    public void aRemovalTheStoreRefusedIsAnsweredAsAFailure() throws Exception {
        this.storage.add(PLAYER, LINKED_DISCORD);
        this.refuseTheStore();

        final boolean threw = this.runUnlink(null);

        assertFalse(threw, "the /unlink interaction threw out of the command on a refused store, so the bot user was"
                + " answered by Discord's own \"The application did not respond\" and learned nothing about why their"
                + " link is still there");
        assertEquals(1, this.answers.size(),
                "the bot user was answered " + this.answers.size() + " times for one refused removal: " + this.answers);
        assertEquals("errorWithMessage", this.answers.get(0),
                "the /unlink interaction told the bot user " + this.answers + " for a removal the store refused:"
                        + " AccountStorage#remove restores the row and throws, so this is not a member with no link, and"
                        + " answering discordCommandUnlinkInvalidCode tells them nothing is linked while the link is"
                        + " still there");
    }

    @Test
    public void aLinkTheStoreRefusedIsAnsweredAsAFailure() throws Exception {
        // A row of its own, so accounts.json exists for the refusal to replace; it must not name the member below, or
        // the command answers discordCommandLinkHasAccount before it ever reaches the store.
        this.storage.add(OTHER_PLAYER, SEEDED_DISCORD);
        this.refuseTheStore();
        final String code = this.accounts.createCode(PLAYER);

        final boolean threw = this.runLink(code);

        assertFalse(threw, "the /link interaction threw out of the command on a refused store, so the bot user was"
                + " answered by Discord's own \"The application did not respond\" and learned nothing about why the"
                + " account is still unlinked");
        assertEquals(1, this.answers.size(),
                "the bot user was answered " + this.answers.size() + " times for one refused link: " + this.answers);
        assertEquals("errorWithMessage", this.answers.get(0),
                "the /link interaction told the bot user " + this.answers + " for a link the store refused:"
                        + " AccountStorage#add restores the row and throws, so nothing was written, and answering"
                        + " discordCommandLinkLinked tells them the account is linked while the file holds nothing");
    }

    @Test
    public void anAcceptedRemovalIsStillAnsweredAsUnlinked() throws Exception {
        this.storage.add(PLAYER, LINKED_DISCORD);

        this.runUnlink(null);

        assertEquals("discordCommandUnlinkUnlinked", this.answers.isEmpty() ? "" : this.answers.get(0),
                "a removal the store accepted was not answered as unlinked: " + this.answers);
    }

    @Test
    public void anAcceptedLinkIsStillAnsweredAsLinked() throws Exception {
        final String code = this.accounts.createCode(PLAYER);

        this.runLink(code);

        assertEquals("discordCommandLinkLinked", this.answers.isEmpty() ? "" : this.answers.get(0),
                "a link the store accepted was not answered as linked: " + this.answers);
    }

    @Test
    public void aMemberWithNoLinkIsStillAnsweredAsNotLinked() throws Exception {
        this.runUnlink(null);

        assertEquals("discordCommandUnlinkInvalidCode", this.answers.isEmpty() ? "" : this.answers.get(0),
                "a member with no link was answered " + this.answers + " instead of discordCommandUnlinkInvalidCode");
    }

    private boolean runUnlink(final String code) {
        final RecordingEvent event = new RecordingEvent(this.member(LINKED_DISCORD), code, this.answers);
        try {
            new UnlinkInteractionCommand(this.accounts).onCommand(event);
            return false;
        } catch (final RuntimeException refused) {
            return true;
        }
    }

    private boolean runLink(final String code) {
        final RecordingEvent event = new RecordingEvent(this.member(UNLINKED_DISCORD), code, this.answers);
        try {
            new LinkInteractionCommand(this.accounts).onCommand(event);
            return false;
        } catch (final RuntimeException refused) {
            return true;
        }
    }

    private InteractionMember member(final String discordId) {
        final InteractionMember member = mock(InteractionMember.class);
        when(member.getId()).thenReturn(discordId);
        return member;
    }

    /** Replaces {@code accounts.json} with a directory, which the store's write cannot land on. */
    private void refuseTheStore() {
        final File accountFile = new File(this.dataFolder, "accounts.json");
        assertTrue(accountFile.delete(), "accounts.json could not be replaced, so no write is refused below");
        assertTrue(accountFile.mkdir(), "accounts.json could not be made a directory, so no write is refused below");
    }

    /**
     * The event Discord hands a command, recorded rather than mocked: {@code replyTl} is varargs, and a matcher that
     * covers them is more machinery than a list of the keys the command answers with.
     */
    private static final class RecordingEvent implements InteractionEvent {
        private final InteractionMember member;
        private final String code;
        private final List<String> answers;

        private RecordingEvent(final InteractionMember member, final String code, final List<String> answers) {
            this.member = member;
            this.code = code;
            this.answers = answers;
        }

        @Override
        public void reply(final String message) {
            this.answers.add(message);
        }

        @Override
        public void replyTl(final String tlKey, final Object... args) {
            this.answers.add(tlKey);
        }

        @Override
        public InteractionMember getMember() {
            return this.member;
        }

        @Override
        public String getStringArgument(final String key) {
            return "code".equals(key) ? this.code : null;
        }

        @Override
        public Long getIntegerArgument(final String key) {
            return null;
        }

        @Override
        public Boolean getBooleanArgument(final String key) {
            return null;
        }

        @Override
        public InteractionMember getUserArgument(final String key) {
            return null;
        }

        @Override
        public InteractionChannel getChannelArgument(final String key) {
            return null;
        }

        @Override
        public InteractionRole getRoleArgument(final String key) {
            return null;
        }

        @Override
        public String getChannelId() {
            return null;
        }
    }
}
