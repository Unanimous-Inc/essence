package dev.essence.core.commands;

import dev.essence.core.User;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Server;

public class Commandpayconfirmtoggle extends EssenceCommand {

    public Commandpayconfirmtoggle() {
        super("payconfirmtoggle");
    }

    @Override
    public void run(final Server server, final User user, final String commandLabel, final String[] args) throws Exception {
        boolean confirmingPay = !user.isPromptingPayConfirm();
        if (commandLabel.contains("payconfirmon")) {
            confirmingPay = true;
        } else if (commandLabel.contains("payconfirmoff")) {
            confirmingPay = false;
        }
        try {
            user.setPromptingPayConfirm(confirmingPay);
        } catch (final IllegalStateException refused) {
            throw new TranslatableException(refused, "errorWithMessage", refused.getMessage());
        }
        user.sendTl(confirmingPay ? "payConfirmToggleOn" : "payConfirmToggleOff");
        user.getConfirmingPayments().clear(); // Clear any outstanding confirmations.
    }
}

