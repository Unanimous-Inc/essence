package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.utils.DateUtil;
import dev.essence.core.utils.NumberUtil;
import dev.essence.legacy.provider.TileEntityProvider;
import org.bukkit.ChatColor;
import org.bukkit.Chunk;
import org.bukkit.Server;
import org.bukkit.World;

import java.lang.management.ManagementFactory;
import java.util.List;
import java.util.logging.Level;

public class Commandgc extends EssenceCommand {
    public Commandgc() {
        super("gc");
    }

    @Override
    protected void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        final double tps = ess.getTimer().getAverageTPS();
        final ChatColor color;
        if (tps >= 18.0) {
            color = ChatColor.GREEN;
        } else if (tps >= 15.0) {
            color = ChatColor.YELLOW;
        } else {
            color = ChatColor.RED;
        }

        sender.sendTl("uptime", DateUtil.formatDateDiff(ManagementFactory.getRuntimeMXBean().getStartTime()));
        sender.sendTl("tps", "" + color + NumberUtil.formatDouble(tps));
        sender.sendTl("gcmax", Runtime.getRuntime().maxMemory() / 1024 / 1024);
        sender.sendTl("gctotal", Runtime.getRuntime().totalMemory() / 1024 / 1024);
        sender.sendTl("gcfree", Runtime.getRuntime().freeMemory() / 1024 / 1024);

        final List<World> worlds = server.getWorlds();
        final TileEntityProvider tileEntityProvider = ess.provider(TileEntityProvider.class);
        for (final World w : worlds) {
            String worldType = "World";
            switch (w.getEnvironment()) {
                case NETHER:
                    worldType = "Nether";
                    break;
                case THE_END:
                    worldType = "The End";
                    break;
            }

            int tileEntities = 0;
            String tileCountFailure = null;

            try {
                for (final Chunk chunk : w.getLoadedChunks()) {
                    tileEntities += tileEntityProvider.getTileEntities(chunk).length;
                }
            } catch (final java.lang.ClassCastException ex) {
                ess.getLogger().log(Level.SEVERE, "Corrupted chunk data on world " + w, ex);
                tileCountFailure = ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage();
            }

            sender.sendTl("gcWorld", worldType, w.getName(), w.getLoadedChunks().length, w.getEntities().size(), tileEntities);
            if (tileCountFailure != null) {
                // The figure above stops at the chunk that threw, so the sender has to hear that it is not a count of
                // the world rather than read it as one.
                sender.sendTl("gcTileCountFailed", w.getName(), tileCountFailure);
            }
        }
    }
}
