package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.legacy.api.TranslatableException;
import dev.essence.api.v2.events.WarpModifyEvent;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Server;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class Commanddelwarp extends EssenceCommand {
    public Commanddelwarp() {
        super("delwarp");
    }

    @Override
    public void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        if (args.length == 0) {
            throw new NotEnoughArgumentsException();
        }
        //Check if warp exists before calling the event
        if (ess.getWarps().isWarp(args[0])) {
            // A warp is named by the spelling the store holds: /warps lists it, the per-warp permission node is built
            // from it and /setwarp answers with it, so deleting MARKET must not report a warp called MARKET.
            final String canonical = ess.getWarps().canonicalName(args[0]);
            Location location;
            try {
                location = ess.getWarps().getWarp(canonical);
            } catch (Exception ignored) {
                // World is unloaded/deleted
                location = null;
            }
            final WarpModifyEvent event = new WarpModifyEvent(sender.getUser(), canonical, location, null, WarpModifyEvent.WarpModifyCause.DELETE);
            Bukkit.getServer().getPluginManager().callEvent(event);
            if (event.isCancelled()) {
                // Another plugin refused the deletion. Saying nothing left the operator believing the warp was gone
                // while every player still warps to it, and deleteWarp is a success claim that cannot be borrowed.
                sender.sendTl("cancelledByAPlugin");
                return;
            }
            ess.getWarps().removeWarp(canonical);
            sender.sendTl("deleteWarp", canonical);
        } else {
            throw new TranslatableException("warpNotExist");
        }
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final CommandSource sender, final String commandLabel, final String[] args) {
        if (args.length == 1) {
            return new ArrayList<>(ess.getWarps().getList());
        } else {
            return Collections.emptyList();
        }
    }
}
