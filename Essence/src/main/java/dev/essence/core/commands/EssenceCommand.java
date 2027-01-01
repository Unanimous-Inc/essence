package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.Essence;
import dev.essence.core.I18n;
import dev.essence.core.IEssenceModule;
import dev.essence.core.Trade;
import dev.essence.core.User;
import dev.essence.core.utils.DateUtil;
import dev.essence.core.utils.FormatUtil;
import dev.essence.core.utils.MaterialUtil;
import dev.essence.core.utils.PrimaryThread;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import dev.essence.legacy.api.IEssence;
import dev.essence.legacy.api.TranslatableException;
import dev.essence.legacy.provider.KnownCommandsProvider;
import org.bukkit.Server;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginIdentifiableCommand;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.StringUtil;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static dev.essence.core.I18n.tlLiteral;

public abstract class EssenceCommand implements IEssenceCommand {
    /**
     * Common time durations (in seconds), for use in tab completion.
     */
    public static final List<String> COMMON_DURATIONS = ImmutableList.of("1", "60", "600", "3600", "86400");
    /**
     * Common date diffs, for use in tab completion
     */
    protected static final List<String> COMMON_DATE_DIFFS = ImmutableList.of("1m", "15m", "1h", "3h", "12h", "1d", "1w", "1mo", "1y");
    private static final Pattern ARGUMENT_PATTERN = Pattern.compile("([ :>])(([\\[<])[A-Za-z |]+[>\\]])");

    private final transient String name;
    private final transient Map<String, String> usageStrings = new LinkedHashMap<>();
    protected transient IEssence ess;
    protected transient IEssenceModule module;

    protected EssenceCommand(final String name) {
        this.name = name;
        for (int i = 1; I18n.hasKey(name + "CommandUsage" + i); i++) {
            final String baseKey = name + "CommandUsage" + i;
            addUsageString(tlLiteral(baseKey), baseKey + "Description");
        }
    }

    private void addUsageString(final String usage, final String description) {
        final StringBuffer buffer = new StringBuffer();
        final Matcher matcher = ARGUMENT_PATTERN.matcher(usage);
        while (matcher.find()) {
            final String color = matcher.group(3).equals("<") ? tlLiteral("commandArgumentRequired") : tlLiteral("commandArgumentOptional");
            matcher.appendReplacement(buffer, "$1" + color + matcher.group(2).replace("|", tlLiteral("commandArgumentOr") + "|" + color) + "<reset>");
        }
        matcher.appendTail(buffer);
        usageStrings.put(buffer.toString(), description);
    }

    @Override
    public Map<String, String> getUsageStrings() {
        return usageStrings;
    }

    /**
     * The subcommands this command dispatches on its first argument, each mapped to the argument
     * placeholders that follow the subcommand name, in order. An empty map means the command takes
     * no subcommands; the help block has to name every one of them.
     */
    public Map<String, String> getSubcommands() {
        return Collections.emptyMap();
    }

    protected static Map<String, String> subcommands(final String... entries) {
        if (entries.length % 2 != 0) {
            throw new IllegalArgumentException("subcommands are declared as name/arguments pairs");
        }
        final Map<String, String> declared = new LinkedHashMap<>();
        for (int index = 0; index < entries.length; index += 2) {
            declared.put(entries[index], entries[index + 1]);
        }
        return Collections.unmodifiableMap(declared);
    }

    /**
     * The subcommand words a sender may be offered: every word, minus the admin-only ones unless the sender holds the
     * admin node those words' run checks.
     */
    protected static List<String> permittedActions(final CommandSource sender, final List<String> actions,
                                                   final List<String> adminActions, final String adminNode) {
        final boolean admin = sender.isAuthorized(adminNode);
        final List<String> options = new ArrayList<>();
        for (final String action : actions) {
            if (admin || !adminActions.contains(action)) {
                options.add(action);
            }
        }
        return options;
    }

    /**
     * The date argument of {@code /tempban}, {@code /tempbanip} and {@code /togglejail} carries the reason with it,
     * and a bare number of seconds cannot be told apart from prose ({@code 60 griefing} reads exactly like
     * {@code 5 apples}), so {@link dev.essence.core.utils.DateUtil#parseDateDiff} rejects both. Retrying on the first
     * word alone keeps the bare-seconds form working while a first word that is not a duration still fails.
     */
    protected static String resolveDateArgument(final String argument) throws Exception {
        try {
            DateUtil.parseDateDiff(argument, true);
            return argument;
        } catch (final TranslatableException e) {
            final int space = argument.indexOf(' ');
            if (!"illegalDate".equals(e.getTlKey()) || space < 0) {
                throw e;
            }
            final String firstWord = argument.substring(0, space);
            DateUtil.parseDateDiff(firstWord, true);
            return firstWord;
        }
    }

    public static String getFinalArg(final String[] args, final int start) {
        final StringBuilder bldr = new StringBuilder();
        for (int i = start; i < args.length; i++) {
            if (i != start) {
                bldr.append(" ");
            }
            bldr.append(args[i]);
        }
        return bldr.toString();
    }

    private boolean canInteractWith(final User interactor, final User interactee) {
        return ess.canInteractWith(interactor, interactee);
    }

    @Override
    public void setEssence(final IEssence ess) {
        this.ess = ess;
    }

    @Override
    public void setEssenceModule(final IEssenceModule module) {
        this.module = module;
    }

    @Override
    public String getName() {
        return name;
    }

    // Get online players - only show vanished if source has permission
    protected User getPlayer(final Server server, final CommandSource sender, final String[] args, final int pos) throws PlayerNotFoundException, NotEnoughArgumentsException {
        return getPlayer(server, sender, args, pos, false);
    }

    protected User getPlayer(final Server server, final CommandSource sender, final String[] args, final int pos, final boolean getOffline) throws PlayerNotFoundException, NotEnoughArgumentsException {
        if (sender.isPlayer()) {
            final User user = ess.getUser(sender.getPlayer());
            return getPlayer(server, user, args, pos, getOffline);
        }
        return getPlayer(server, args, pos, true, getOffline);
    }

    // Get online players - only show vanished if source has permission
    protected User getPlayer(final Server server, final CommandSource sender, final String searchTerm) throws PlayerNotFoundException, NotEnoughArgumentsException {
        if (sender.isPlayer()) {
            final User user = ess.getUser(sender.getPlayer());
            return getPlayer(server, user, searchTerm, user.canInteractVanished(), false);
        }
        return getPlayer(server, searchTerm, true, false);
    }

    // Get online players - only show vanished if source has permission
    protected User getPlayer(final Server server, final User user, final String[] args, final int pos) throws PlayerNotFoundException, NotEnoughArgumentsException {
        return getPlayer(server, user, args, pos, false);
    }

    protected User getPlayer(final Server server, final User user, final String[] args, final int pos, final boolean getOffline) throws PlayerNotFoundException, NotEnoughArgumentsException {
        return getPlayer(server, user, args, pos, user.canInteractVanished(), getOffline);
    }

    // Get online or offline players, this method allows for raw access
    protected User getPlayer(final Server server, final String[] args, final int pos, final boolean getHidden, final boolean getOffline) throws PlayerNotFoundException, NotEnoughArgumentsException {
        return getPlayer(server, null, args, pos, getHidden, getOffline);
    }

    User getPlayer(final Server server, final User sourceUser, final String[] args, final int pos, final boolean getHidden, final boolean getOffline) throws PlayerNotFoundException, NotEnoughArgumentsException {
        if (args.length <= pos) {
            throw new NotEnoughArgumentsException();
        }
        if (args[pos].isEmpty()) {
            throw new PlayerNotFoundException();
        }
        return getPlayer(server, sourceUser, args[pos], getHidden, getOffline);
    }

    // Get online or offline players, this method allows for raw access
    protected User getPlayer(final Server server, final String searchTerm, final boolean getHidden, final boolean getOffline) throws PlayerNotFoundException {
        return getPlayer(server, null, searchTerm, getHidden, getOffline);
    }

    private User getPlayer(final Server server, final User sourceUser, final String searchTerm, final boolean getHidden, final boolean getOffline) throws PlayerNotFoundException {
        return ess.matchUser(server, sourceUser, searchTerm, getHidden, getOffline);
    }

    @Override
    public final void run(final Server server, final User user, final String commandLabel, final Command cmd, final String[] args) throws Exception {
        final Trade charge = new Trade(this.getName(), ess);
        charge.isAffordableFor(user);
        run(server, user, commandLabel, args);
        charge.charge(user);
    }

    protected void run(final Server server, final User user, final String commandLabel, final String[] args) throws Exception {
        run(server, user.getSource(), commandLabel, args);
    }

    @Override
    public final void run(final Server server, final CommandSource sender, final String commandLabel, final Command cmd, final String[] args) throws Exception {
        run(server, sender, commandLabel, args);
    }

    protected void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        throw new TranslatableException("onlyPlayers", commandLabel);
    }

    @Override
    public final List<String> tabComplete(final Server server, final User user, final String commandLabel, final Command cmd, final String[] args) {
        if (args.length == 0) {
            // Shouldn't happen, but bail out early if it does so that args[0] can always be used
            return Collections.emptyList();
        }
        final List<String> options = getTabCompleteOptions(server, user, commandLabel, args);
        if (options == null) {
            return null;
        }
        return StringUtil.copyPartialMatches(args[args.length - 1], options, Lists.newArrayList());
    }

    // Doesn't need to do any starts-with checks
    protected List<String> getTabCompleteOptions(final Server server, final User user, final String commandLabel, final String[] args) {
        return getTabCompleteOptions(server, user.getSource(), commandLabel, args);
    }

    @Override
    public final List<String> tabComplete(final Server server, final CommandSource sender, final String commandLabel, final Command cmd, final String[] args) {
        if (args.length == 0) {
            // Shouldn't happen, but bail out early if it does so that args[0] can always be used
            return Collections.emptyList();
        }
        final List<String> options = getTabCompleteOptions(server, sender, commandLabel, args);
        if (options == null) {
            return null;
        }
        return StringUtil.copyPartialMatches(args[args.length - 1], options, Lists.newArrayList());
    }

    // Doesn't need to do any starts-with checks
    protected List<String> getTabCompleteOptions(final Server server, final CommandSource sender, final String commandLabel, final String[] args) {
        // No tab completion results
        return getPlayers(sender);
    }

    boolean canInteractWith(final CommandSource interactor, final User interactee) {
        return ess.canInteractWith(interactor, interactee);
    }

    /**
     * Gets a list of all player names that can be seen with by the given CommandSource,
     * for tab completion.
     */
    protected List<String> getPlayers(final CommandSource interactor) {
        final List<String> players = Lists.newArrayList();
        for (final User user : ess.getOnlineUsers()) {
            if (canInteractWith(interactor, user)) {
                players.add(ess.getSettings().changeTabCompleteName() ? FormatUtil.stripFormat(user.getDisplayName()) : user.getName());
            }
        }
        return players;
    }

    /**
     * Gets a list of all player names that can be seen with by the given User,
     * for tab completion.
     */
    protected List<String> getPlayers(final User interactor) {
        return getPlayers(interactor.getSource());
    }

    /**
     * Gets a list of tab-completable items that start with the given name.
     * Due to the number of items, this may not return the entire list.
     */
    protected List<String> getItems() {
        return new ArrayList<>(ess.getItemDb().listNames());
    }

    /**
     * Gets a list of tab-completable items usable for "getMatching".
     */
    protected List<String> getMatchingItems(final String arg) {
        final List<String> items = Lists.newArrayList("hand", "inventory", "blocks");
        if (!arg.isEmpty()) {
            // Emphasize the other items if they haven't entered anything yet.
            items.addAll(getItems());
        }
        return items;
    }

    /**
     * Tab-completes the amount argument of an item command from the item typed before it.
     *
     * <p>The item is resolved the way the command resolves it, through the item database, which throws
     * for anything it does not recognise. Every failure keeps the vanilla default rather than escaping:
     * a completer that throws spams the player's console, and a loose suggestion is cheaper than a stack
     * trace. Items that do not stack only ever suggest 1.</p>
     */
    protected List<String> getAmountCompletions(final String itemArg) {
        int maxStackSize = MaterialUtil.DEFAULT_MAX_STACK_SIZE;
        try {
            maxStackSize = MaterialUtil.getMaxStackSize(this.ess.getItemDb().get(itemArg));
        } catch (final Throwable ignored) {
            // Unresolvable item, e.g. "hand" or a half-typed name: keep the default.
        }
        return maxStackSize > 1 ? Lists.newArrayList("1", String.valueOf(maxStackSize)) : Lists.newArrayList("1");
    }

    /**
     * Lists all commands.
     */
    protected final List<String> getCommands(Server server) {
        final Map<String, Command> commandMap = Maps.newHashMap(this.ess.provider(KnownCommandsProvider.class).getKnownCommands());
        final List<String> commands = Lists.newArrayListWithCapacity(commandMap.size());
        for (final Command command : commandMap.values()) {
            if (!(command instanceof PluginIdentifiableCommand)) {
                continue;
            }
            commands.add(command.getName());
        }
        return commands;
    }

    /**
     * Lists all plugin names
     *
     * @param server Server instance
     * @return List of plugin names
     */
    protected final List<String> getPlugins(final Server server) {
        final List<String> plugins = Lists.newArrayList();
        for (final Plugin p : server.getPluginManager().getPlugins()) {
            plugins.add(p.getName());
        }
        return plugins;
    }

    /**
     * Attempts to tab-complete a command or its arguments.
     */
    protected final List<String> tabCompleteCommand(final CommandSource sender, final Server server, final String label, final String[] args, final int index) {
        // TODO: Pass this to the real commandmap
        final Command command = server.getPluginCommand(label);
        if (command == null) {
            return Collections.emptyList();
        }

        final int numArgs = args.length - index - 1;
        if (ess.getSettings().isDebug()) {
            ess.getLogger().info(numArgs + " " + index + " " + Arrays.toString(args));
        }
        String[] effectiveArgs = new String[numArgs];
        System.arraycopy(args, index, effectiveArgs, 0, numArgs);
        if (effectiveArgs.length == 0) {
            effectiveArgs = new String[] {""};
        }
        if (ess.getSettings().isDebug()) {
            ess.getLogger().info(command + " -- " + Arrays.toString(effectiveArgs));
        }

        return command.tabComplete(sender.getSender(), label, effectiveArgs);
    }

    @Override
    public void showError(final CommandSender sender, final Throwable throwable, final String commandLabel) {
        ess.showError(new CommandSource((Essence) ess, sender), throwable, commandLabel);
    }

    /**
     * Sends from wherever a teleport future completes. {@link dev.essence.core.AsyncTeleport} finishes the
     * future in the continuation of the chunk load or of the teleport it started, and nothing in our code says which
     * thread that continuation is on: a send from a worker thread reaches a player's connection off the primary one.
     * Running inline when the caller is already there keeps every existing ordering, so no announcement moves a tick
     * later on a normal server.
     * <p>
     * {@code Jails#runOnPrimaryThread} is the same seam for the jail's continuations; the two should collapse into one
     * helper the next time either is touched.
     *
     * @param send the message to deliver
     */
    protected void sendOnPrimaryThread(final Runnable send) {
        PrimaryThread.run(this.ess, send);
    }

    public CompletableFuture<Boolean> getNewExceptionFuture(final CommandSource sender, final String commandLabel) {
        final CompletableFuture<Boolean> future = new CompletableFuture<>();
        future.exceptionally(e -> {
            showError(sender.getSender(), e, commandLabel);
            return false;
        });
        return future;
    }

    /**
     * A future for a teleport: a failure is reported to the sender the way
     * {@link #getNewExceptionFuture(CommandSource, String)} reports it, and a refusal tells the teleportee
     * that the teleport did not happen.
     *
     * <p>A refusal is a normal answer rather than an error, so it never reaches the exception handler: a
     * command that announces the move on success would otherwise leave a player who stayed put with no
     * word at all. A cooldown already names the wait it refuses for, so its refusal is told twice - the
     * wait, then the outcome - rather than leaving either out.</p>
     *
     * @param teleportee the user the command is teleporting
     * @param sender the sender to report a failure to
     * @param commandLabel the command a failure is reported against
     * @return the future to hand to the teleport
     */
    public CompletableFuture<Boolean> getNewTeleportFuture(final User teleportee, final CommandSource sender, final String commandLabel) {
        final CompletableFuture<Boolean> future = this.getNewExceptionFuture(sender, commandLabel);
        future.thenAccept(success -> {
            if (!success) {
                this.sendOnPrimaryThread(() -> teleportee.sendTl("teleportRefused"));
            }
        });
        return future;
    }
}
