package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.IEssenceModule;
import dev.essence.core.User;
import dev.essence.legacy.api.IEssence;
import dev.essence.legacy.api.TranslatableException;

import java.util.List;

public class EssenceTreeNode {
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
