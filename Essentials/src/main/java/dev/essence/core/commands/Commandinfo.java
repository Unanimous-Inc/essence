package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.textreader.KeywordReplacer;
import dev.essence.core.textreader.TextInput;
import dev.essence.core.textreader.TextPager;
import org.bukkit.Server;

public class Commandinfo extends EssentialsCommand {
    public Commandinfo() {
        super("info");
    }

    @Override
    protected void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        if (sender.isPlayer()) {
            ess.getUser(sender.getPlayer()).setDisplayNick();
        }

        final TextPager pager = new TextPager(new KeywordReplacer(new TextInput(sender, "info", true, ess), sender, ess));
        pager.showPage(args.length > 0 ? args[0] : null, args.length > 1 ? args[1] : null, commandLabel, sender);
    }
}
