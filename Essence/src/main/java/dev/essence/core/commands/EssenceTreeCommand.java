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
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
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
            // A node that states no permission is not listed: the tree may only offer words the sender can run, and a
            // node that inherits visibility by omission is the defect this listing had (main 47c78700f: every node
            // name was offered to every sender, and each node's own run answered noPerm).
            if (!node.hidden() && !node.permissions().isEmpty()) {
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

    @Override
    public Map<String, String> getSubcommands() {
        final Map<String, String> subcommands = new LinkedHashMap<>();
        for (final EssenceTreeNode node : new LinkedHashSet<>(this.nodes.values())) {
            if (!node.hidden() && !node.permissions().isEmpty()) {
                subcommands.put(node.names()[0], node.usageArguments());
            }
        }
        return subcommands;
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
            final List<String> usable = new ArrayList<>();
            for (final String name : publicNodes) {
                final EssenceTreeNode node = nodes.get(name);
                if (node != null && node.isAvailable() && holdsAny(sender, node.permissions())) {
                    usable.add(name);
                }
            }
            return usable;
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

    /**
     * Whether a sender holds any of a node's permissions, the rule {@link EssenceTreeNode#permissions()} states.
     *
     * @param sender the sender the completion is for
     * @param permissions the node's permission nodes
     * @return true when the sender holds at least one
     */
    private static boolean holdsAny(final CommandSource sender, final List<String> permissions) {
        for (final String permission : permissions) {
            if (sender.isAuthorized(permission)) {
                return true;
            }
        }
        return false;
    }
}
