package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.IEssenceModule;
import dev.essence.core.User;
import dev.essence.legacy.api.IEssence;
import org.bukkit.Server;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.HashSet;
import java.util.TreeMap;

public class EssenceTreeCommand extends EssenceCommand {
    /**
     * The sub-commands, keyed case-insensitively because every command label in Bukkit is: {@code /essence
     * Reload} is the same command as {@code /essence reload}, and a plain {@code HashMap} answered the first
     * with the usage line while tab completion offered the second. A {@code TreeMap} on
     * {@link String#CASE_INSENSITIVE_ORDER} keeps the spelling a node was registered under as the key that
     * iteration and the public listing see.
     */
    private final Map<String, EssenceTreeNode> nodes = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    private final List<String> publicNodes = new ArrayList<>();

    public EssenceTreeCommand(final String command) {
        super(command);
    }

    protected void registerNode(final EssenceTreeNode node) {
        for (final String name : node.names()) {
            nodes.put(name, node);
            if (!node.hidden()) {
                publicNodes.add(name);
            }
        }

        node.setEssence(ess);
        node.setEssenceModule(module);
        node.setParent(this);
    }

    @Override
    public void setEssence(final IEssence ess) {
        super.setEssence(ess);
        for (final EssenceTreeNode node : new HashSet<>(nodes.values())) {
            node.setEssence(ess);
        }
    }

    @Override
    public void setEssenceModule(final IEssenceModule module) {
        super.setEssenceModule(module);
        for (final EssenceTreeNode node : new HashSet<>(nodes.values())) {
            node.setEssenceModule(module);
        }
    }

    public void runDefault(final User user, final String commandLabel) throws Exception {
        runDefault(user.getSource(), commandLabel);
    }

    public void runDefault(final CommandSource sender, final String commandLabel) throws Exception {
        throw new NotEnoughArgumentsException();
    }

    @Override
    protected final void run(final Server server, final User user, final String commandLabel, final String[] args) throws Exception {
        run(server, user.getSource(), commandLabel, args);
    }

    @Override
    protected void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        if (args.length == 0) {
            if (sender.isPlayer() && sender.getUser() != null) {
                runDefault((User) sender.getUser(), commandLabel);
            } else {
                runDefault(sender, commandLabel);
            }
        } else {
            final EssenceTreeNode node = nodes.get(args[0]);
            if (node != null) {
                final String[] newArgs = Arrays.copyOfRange(args, 1, args.length);
                if (sender.isPlayer() && sender.getUser() != null) {
                    node.run((User) sender.getUser(), commandLabel, newArgs);
                } else {
                    node.run(sender, commandLabel, newArgs);
                }
            } else {
                throw new NotEnoughArgumentsException();
            }
        }
    }

    @Override
    protected final List<String> getTabCompleteOptions(final Server server, final User user, final String commandLabel, final String[] args) {
        return getTabCompleteOptions(server, user.getSource(), commandLabel, args);
    }

    @Override
    protected final List<String> getTabCompleteOptions(final Server server, final CommandSource sender, final String commandLabel, final String[] args) {
        if (args.length == 1) {
            return publicNodes;
        }

        final EssenceTreeNode node = nodes.get(args[0]);
        if (node != null) {
            final String[] newArgs = Arrays.copyOfRange(args, 1, args.length);
            if (sender.isPlayer() && sender.getUser() != null) {
                return node.tabComplete((User) sender.getUser(), commandLabel, newArgs);
            } else {
                return node.tabComplete(sender, commandLabel, newArgs);
            }
        }

        return Collections.emptyList();
    }
}
