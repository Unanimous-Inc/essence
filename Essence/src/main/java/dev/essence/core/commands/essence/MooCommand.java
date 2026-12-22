package dev.essence.core.commands.essence;

import dev.essence.core.CommandSource;
import dev.essence.core.commands.EssenceTreeNode;
import dev.essence.core.utils.RegistryUtil;
import com.google.common.collect.Lists;
import org.bukkit.Sound;
import org.bukkit.entity.Player;

import java.util.Collections;
import java.util.List;

/**
 * {@code /essence moo} prints the cow to the player or the log.
 *
 * <p>Hidden from tab completion and gated by nothing beyond {@code essence.essence}. That is deliberate: its only effect
 * is a few lines of text, and a permission nobody names is worse than a node whose reachability is written down.
 * Anything added here that does more than print needs its own node.</p>
 */
public class MooCommand extends EssenceTreeNode {

    @Override
    protected List<String> permissions() {
        return Collections.emptyList();
    }

    private static final Sound MOO_SOUND = RegistryUtil.valueOf(Sound.class, "COW_IDLE", "ENTITY_COW_MILK");
    private static final String[] CONSOLE_MOO = new String[] {"         (__)", "         (oo)", "   /------\\/", "  / |    ||", " *  /\\---/\\", "    ~~   ~~", "....\"Have you mooed today?\"..."};
    private static final String[] PLAYER_MOO = new String[] {"            (__)", "            (oo)", "   /------\\/", "  /  |      | |", " *  /\\---/\\", "    ~~    ~~", "....\"Have you mooed today?\"..."};

    public MooCommand() {
        super(new String[]{"moo"}, true);
    }

    @Override
    protected void run(final CommandSource sender, final String commandLabel, final String[] args) {
        if (args.length == 1 && args[0].equals("moo")) {
            for (final String s : CONSOLE_MOO) {
                ess.getLogger().info(s);
            }
            for (final Player player : ess.getOnlinePlayers()) {
                player.sendMessage(PLAYER_MOO);
                player.playSound(player.getLocation(), MOO_SOUND, 1, 1.0f);
            }
        } else {
            if (sender.isPlayer()) {
                sender.getSender().sendMessage(PLAYER_MOO);
                final Player player = sender.getPlayer();
                player.playSound(player.getLocation(), MOO_SOUND, 1, 1.0f);

            } else {
                sender.getSender().sendMessage(CONSOLE_MOO);
            }
        }
    }

    @Override
    protected List<String> tabComplete(CommandSource sender, String commandLabel, String[] args) {
        if (args.length == 1) {
            return Lists.newArrayList("moo");
        }
        return Collections.emptyList();
    }
}
