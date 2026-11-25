package dev.essence.discord.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.commands.EssentialsCommand;
import dev.essence.discord.JDADiscordService;
import org.bukkit.Server;

public class Commanddiscord extends EssentialsCommand {
    public Commanddiscord() {
        super("discord");
    }

    @Override
    protected void run(Server server, CommandSource sender, String commandLabel, String[] args) {
        sender.sendTl("discordCommandLink", ((JDADiscordService) module).getSettings().getDiscordUrl());
    }
}
