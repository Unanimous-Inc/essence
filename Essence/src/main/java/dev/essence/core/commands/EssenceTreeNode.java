package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.IEssenceModule;
import dev.essence.core.User;
import dev.essence.legacy.api.IEssence;
import dev.essence.legacy.api.TranslatableException;

import java.util.List;

public abstract class EssenceTreeNode {
    private final String[] names;
    private final boolean hidden;
    protected transient IEssence ess;
    protected transient IEssenceModule module;
    protected transient EssenceTreeCommand parent;

    public EssenceTreeNode(final String... names) {
        this(names, false);
    }

    public EssenceTreeNode(final String[] names, final boolean hidden) {
        this.names = names;
        this.hidden = hidden;
    }

    protected void setEssence(final IEssence ess) {
        this.ess = ess;
    }

    protected void setEssenceModule(final IEssenceModule module) {
        this.module = module;
    }

    protected void setParent(final EssenceTreeCommand parent) {
        this.parent = parent;
    }

    public String[] names() {
        return names;
    }

    public boolean hidden() {
        return hidden;
    }

    /**
     * The argument placeholders that follow this node's name in its usage line.
     */
    public String usageArguments() {
        return "";
    }

    /**
     * Whether the feature behind this node is switched on, so {@code /essence} does not offer a node whose module is
     * disabled and the node refuses to run one.
     *
     * @return true unless the node's module is off
     */
    protected boolean isAvailable() {
        return true;
    }

    /**
     * The permission nodes a sender must hold for {@code /essence}'s completion to offer this node.
     *
     * <p>A node is offered when the sender holds <strong>any</strong> of them: {@code homes} is a word for two
     * separately granted halves, {@code essence.essence.homes.fix} and {@code essence.essence.homes.delete}, so it is
     * visible to a sender holding either even though one of its sub-commands will refuse that sender.</p>
     *
     * <p>The method is abstract rather than defaulted on purpose. A node that states no permission is not offered by
     * the tree at all - {@link EssenceTreeCommand#registerNode} only lists a name whose node states one - and the
     * abstract method is what makes that a compile error for a new node instead of a visibility it inherits by
     * omission. A node that is hidden by intent ({@link #hidden()}) states nothing and returns an empty list.</p>
     *
     * @return the permission nodes that make this sub-command usable, or an empty list when it states none
     */
    protected abstract List<String> permissions();

    protected void run(final User user, final String commandLabel, final String[] args) throws Exception {
        run(user.getSource(), commandLabel, args);
    }

    protected void run(final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        throw new TranslatableException("onlyPlayers", commandLabel);
    }

    protected List<String> tabComplete(final User user, final String commandLabel, final String[] args) {
        return tabComplete(user.getSource(), commandLabel, args);
    }

    protected List<String> tabComplete(final CommandSource sender, final String commandLabel, final String[] args) {
        return parent.getPlayers(sender);
    }
}
