package dev.essence.core.commands;

import dev.essence.core.Backup;
import dev.essence.core.CommandSource;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Server;

public class Commandbackup extends EssenceCommand {
    public Commandbackup() {
        super("backup");
    }

    @Override
    protected void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        final Backup backup = ess.getBackup();
        if (backup == null) {
            throw new TranslatableException("backupDisabled");
        }
        final String command = ess.getSettings().getBackupCommand();
        if (command == null || "".equals(command) || "save-all".equalsIgnoreCase(command)) {
            throw new TranslatableException("backupDisabled");
        }
        if (!backup.start(sender)) {
            // A backup already running is left alone: telling the operator another one started leaves them counting
            // two where the guard started one.
            sender.sendTl("backupAlreadyRunning");
            return;
        }
        sender.sendTl("backupStarted");
    }
}
