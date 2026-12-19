package dev.essence.core.commands;

import dev.essence.core.User;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Server;

public class Commandclearinventoryconfirmtoggle extends EssenceCommand {

    public Commandclearinventoryconfirmtoggle() {
        super("clearinventoryconfirmtoggle");
    }

    @Override
    public void run(final Server server, final User user, final String commandLabel, final String[] args) throws Exception {
        boolean confirmingClear = !user.isPromptingClearConfirm();
        if (commandLabel.toLowerCase().endsWith("on")) {
            confirmingClear = true;
        } else if (commandLabel.toLowerCase().endsWith("off")) {
            confirmingClear = false;
        }
        try {
            user.setPromptingClearConfirm(confirmingClear);
        } catch (final IllegalStateException refused) {
            throw new TranslatableException(refused, "errorWithMessage", refused.getMessage());
        }
        if (confirmingClear) {
            user.sendTl("clearInventoryConfirmToggleOn");
        } else {
            user.sendTl("clearInventoryConfirmToggleOff");
        }
        user.setConfirmingClearCommand(null);
    }
}

