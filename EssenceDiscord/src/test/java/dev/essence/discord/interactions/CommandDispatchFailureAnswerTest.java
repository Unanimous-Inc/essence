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
package dev.essence.discord.interactions;

import dev.essence.api.v2.services.discord.InteractionCommand;
import dev.essence.api.v2.services.discord.InteractionEvent;
import dev.essence.core.Essence;
import dev.essence.core.I18n;
import dev.essence.core.adventure.AdventureFacet;
import dev.essence.core.adventure.AdventureUtil;
import dev.essence.discord.DiscordSettings;
import dev.essence.discord.EssenceDiscord;
import dev.essence.discord.JDADiscordService;
import dev.essence.legacy.api.IEssence;
import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;
import net.dv8tion.jda.api.interactions.InteractionHook;
import net.dv8tion.jda.api.interactions.commands.Command;
import net.dv8tion.jda.api.requests.restaction.CommandListUpdateAction;
import net.dv8tion.jda.api.requests.restaction.WebhookMessageEditAction;
import net.dv8tion.jda.api.requests.restaction.interactions.ReplyCallbackAction;
import net.dv8tion.jda.api.utils.messages.MessageEditData;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Pins what a Discord slash command that threw leaves the person who ran it with.
 *
 * <p>{@code InteractionControllerImpl#onSlashCommandInteraction} defers the reply — which is what puts "Essence is
 * thinking…" in the channel — and then hands {@code command.onCommand} to the main thread with no guard around it. A
 * command that throws takes the deferred reply with it: the throw leaves the scheduled task, Bukkit logs it to the
 * console, and the interaction is never edited, so the person who asked keeps the thinking bubble for as long as they
 * look at it. The console record survives; the answer does not.</p>
 *
 * <p>What the user is told is {@code internalError}, not the throw's own message: an unexpected {@code RuntimeException}
 * carries whatever the failing code happened to put in it — a file path, an internal state name — and the module
 * already has a sentence for exactly this case, the one that points at the console and {@code /ess dump}.
 * {@code errorWithMessage} stays for the paths that carry a controlled refusal.</p>
 *
 * <p>The mirror is pinned too: a command that answered is answered exactly once, so a fix that answers a failure on
 * every path fails here.</p>
 */
public class CommandDispatchFailureAnswerTest {

    private InteractionControllerImpl controller;
    private CommandListUpdateAction updates;
    private Runnable dispatch;
    private Throwable escaped;
    private I18n i18n;
    private final List<String> answers = new ArrayList<>();

    @BeforeEach
    public void standUpController() {
        final DiscordSettings settings = mock(DiscordSettings.class);
        when(settings.getCommandSnowflakes(anyString())).thenReturn(null);

        final EssenceDiscord plugin = mock(EssenceDiscord.class);
        final Essence essence = mock(Essence.class);
        when(essence.scheduleSyncDelayedTask(any(Runnable.class))).thenAnswer(invocation -> {
            CommandDispatchFailureAnswerTest.this.dispatch = invocation.getArgument(0);
            return 1;
        });
        when(plugin.getEss()).thenReturn(essence);

        final Guild guild = mock(Guild.class);
        this.updates = mock(CommandListUpdateAction.class);
        when(this.updates.addCommands(anyCollection())).thenReturn(this.updates);
        when(guild.updateCommands()).thenReturn(this.updates);

        final JDADiscordService jda = mock(JDADiscordService.class);
        when(jda.getJda()).thenReturn(mock(JDA.class));
        when(jda.getPlugin()).thenReturn(plugin);
        when(jda.getSettings()).thenReturn(settings);
        when(jda.getGuild()).thenReturn(guild);

        final AdventureFacet facet = mock(AdventureFacet.class);
        when(facet.miniToLegacy(anyString())).thenAnswer(invocation -> invocation.getArgument(0));
        AdventureUtil.setAdventureFacet(facet);

        final IEssence ess = mock(IEssence.class);
        when(ess.getLogger()).thenReturn(Logger.getLogger("command-dispatch-failure-test"));
        this.i18n = new I18n(ess);
        this.i18n.onEnable();
        this.i18n.updateLocale("en");

        this.controller = new InteractionControllerImpl(jda);
    }

    @AfterEach
    public void clearFacet() {
        AdventureUtil.setAdventureFacet(null);
        this.i18n.onDisable();
        this.answers.clear();
    }

    @Test
    public void aCommandThatThrewIsAnsweredAsAFailure() throws Exception {
        final InteractionCommand command = this.register("boom");
        doThrow(new IllegalStateException("boom exploded")).when(command).onCommand(any(InteractionEvent.class));

        this.runInteraction("boom");

        assertEquals(1, this.answers.size(),
                "the Discord user who ran /boom was told " + this.answers + " for a slash command that threw"
                        + (this.escaped == null ? "" : " - the throw left the scheduled task as " + this.escaped
                        + ", which only the console sees, so the deferred reply is never edited and the user is left"
                        + " on the thinking bubble with nothing to read"));
        assertTrue(this.answers.get(0).contains("attach the output of"),
                "the Discord user who ran /boom was told " + this.answers.get(0) + " instead of the internal-error"
                        + " sentence: an unexpected throw is not a message we can paraphrase safely, and the sentence"
                        + " that sends them to the console and /ess dump is the one that fits it");
        assertFalse(this.answers.get(0).contains("boom exploded"),
                "the Discord user who ran /boom was told " + this.answers.get(0) + ", which carries the throw's own"
                        + " message: what a RuntimeException says is the failing code's text, not a sentence written"
                        + " for a player");
    }

    @Test
    public void aCommandThatAnsweredIsNotAnsweredTwice() throws Exception {
        final InteractionCommand command = this.register("fine");
        doAnswer(invocation -> {
            ((InteractionEvent) invocation.getArgument(0)).reply("ran fine");
            return null;
        }).when(command).onCommand(any(InteractionEvent.class));

        this.runInteraction("fine");

        assertEquals(1, this.answers.size(),
                "a slash command that answered was answered " + this.answers.size() + " times: " + this.answers);
        assertEquals("ran fine", this.answers.get(0),
                "a slash command that answered was answered " + this.answers.get(0) + " instead of its own answer");
    }

    /**
     * Registers the command the way a real one arrives — through the batch queue and the guild update that confirms
     * it — so the interaction finds it in the controller's own map rather than in a field the test reached into.
     */
    private InteractionCommand register(final String name) throws Exception {
        final InteractionCommand command = mock(InteractionCommand.class);
        when(command.getName()).thenReturn(name);
        when(command.getDescription()).thenReturn("a command called " + name);
        when(command.getArguments()).thenReturn(null);

        final List<Consumer<? super List<Command>>> completions = new ArrayList<>();
        doAnswer(invocation -> {
            completions.add(invocation.getArgument(0));
            return null;
        }).when(this.updates).queue(any(), any());

        this.controller.registerCommand(command);
        this.controller.processBatchRegistration();

        final Command registered = mock(Command.class);
        when(registered.getName()).thenReturn(name);
        when(registered.getId()).thenReturn("1");
        completions.get(0).accept(Collections.singletonList(registered));
        return command;
    }

    /**
     * Runs one slash command interaction and then the task the controller scheduled for it, keeping the throw the
     * failing dispatch leaves behind so the red names it instead of dying on the fixture.
     */
    private void runInteraction(final String name) {
        final InteractionHook hook = mock(InteractionHook.class);
        final WebhookMessageEditAction<Message> edit = mock(WebhookMessageEditAction.class);
        when(hook.editOriginal(any(MessageEditData.class))).thenReturn(edit);
        doAnswer(invocation -> {
            this.answers.add(((MessageEditData) invocation.getArgument(0)).getContent());
            return edit;
        }).when(hook).editOriginal(any(MessageEditData.class));

        final SlashCommandInteractionEvent event = mock(SlashCommandInteractionEvent.class);
        when(event.getGuild()).thenReturn(mock(Guild.class));
        when(event.getMember()).thenReturn(mock(Member.class));
        when(event.getName()).thenReturn(name);
        when(event.deferReply(anyBoolean())).thenReturn(mock(ReplyCallbackAction.class));
        when(event.getHook()).thenReturn(hook);

        this.controller.onSlashCommandInteraction(event);

        this.escaped = null;
        try {
            this.dispatch.run();
        } catch (final Throwable thrown) {
            this.escaped = thrown;
        }
    }
}
