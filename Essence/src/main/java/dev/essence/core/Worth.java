package dev.essence.core;

import dev.essence.core.commands.NotEnoughArgumentsException;
import dev.essence.core.config.ConfigCandidateException;
import dev.essence.core.config.ConfigurateUtil;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.core.config.reload.ChangeCounts;
import dev.essence.core.config.reload.ConfigDiff;
import dev.essence.core.craftbukkit.Inventories;
import dev.essence.core.utils.VersionUtil;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.spongepowered.configurate.CommentedConfigurationNode;
import org.spongepowered.configurate.ConfigurateException;
import org.spongepowered.configurate.serialize.SerializationException;

import java.io.File;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public class Worth implements IConf {
    /**
     * The amount argument that asks for everything: the {@code -1} {@code itemNotEnough3} tells every
     * player to type, which is also what an absent argument means.
     */
    public static final int ALL = -1;
    private static final BigDecimal UNSET = BigDecimal.ONE.negate();
    private static final int WARNING_EXAMPLES = 5;

    private final EssenceConfiguration config;
    /** The prices being served, built whole and published with one assignment. */
    private volatile Snapshot snapshot = Snapshot.EMPTY;

    public Worth(final File dataFolder) {
        this.config = new EssenceConfiguration(new File(dataFolder, "worth.yml"), "/worth.yml");
        this.config.load();
        this.indexPrices(true);
    }

    /**
     * Get the value of an item stack from the config.
     *
     * @param ess       The Essence instance.
     * @param itemStack The item stack to look up in the config.
     * @return The price from the config.
     */
    public BigDecimal getPrice(final IEssence ess, final ItemStack itemStack) {
        // Config keys are indexed under the same normalised form, so 'oak_log', 'oaklog' and
        // 'OAK_LOG' all land on OAK_LOG without the operator having to pick one spelling.
        final CommentedConfigurationNode entry = this.snapshot.prices.get(normalize(itemStack.getType().toString()));
        if (entry == null) {
            return null;
        }

        // Note that we always default to BigDecimal.ONE.negate(), equivalent to -1
        BigDecimal result = UNSET;

        if (entry.isMap()) {
            if (VersionUtil.PRE_FLATTENING) {
                // Check for matches with data value from stack
                result = unwrap(entry.node(String.valueOf(itemStack.getDurability())));
            }

            // Check for matches with data value 0
            if (result.signum() < 0 && entry.childrenMap().size() == 1) {
                result = unwrap(entry.node("0"));
            }

            // Check for matches with data value wildcard
            if (result.signum() < 0) {
                result = unwrap(entry.node("*"));
            }
        } else {
            // Check for matches with item name alone
            result = unwrap(entry);
        }

        if (result.signum() < 0) {
            return null;
        }
        return result;
    }

    /**
     * Read an amount argument as a whole number of items.
     * <p>
     * Anything but digits is a typo, not a different number, so it is refused rather than
     * re-read: stripping the junk turns {@code 1.5} into 15 and {@code -5} into a negative
     * amount that the caller then tops up from the inventory. The one suffix the commands do
     * understand is the trailing {@code s} that turns the count into whole stacks.
     *
     * @param arg The raw amount argument.
     * @return The amount, in items.
     * @throws NumberFormatException If the argument is not a whole number.
     */
    public static int parseAmount(final String arg) {
        final String digits = digitsOf(arg);
        if (!digits.matches("[0-9]+")) {
            throw new NumberFormatException("Not a whole number: " + arg);
        }
        return Integer.parseInt(digits);
    }

    /**
     * Read the optional amount argument that {@code /sell} and {@code /worth} share.
     * <p>
     * An absent argument means everything, and so does {@code -1}, because {@code itemNotEnough3}
     * tells every player to type it. A count has to be a positive whole number: a typed zero, or any
     * other negative, used to be topped up from the inventory by {@link #getAmount}, which is how
     * {@code /sell diamond 0} sold all thirty diamonds, so it is refused here instead. The trailing
     * {@code s} that turns a count into whole stacks changes neither rule, so {@code -1s} asks for
     * everything as well.
     *
     * @param args The command arguments, of which the second one is the amount.
     * @return The count asked for, or {@link #ALL} for everything.
     * @throws NotEnoughArgumentsException If the argument is neither a count nor {@code -1}.
     */
    public static int amountArgument(final String[] args) throws NotEnoughArgumentsException {
        if (args.length < 2) {
            return ALL;
        }
        final String arg = args[1];
        // The stack suffix is already dropped here, so '-1s' reads as the same request for everything.
        if (digitsOf(arg).equals(Integer.toString(ALL))) {
            return ALL;
        }

        final int amount;
        try {
            amount = parseAmount(arg);
        } catch (final NumberFormatException ex) {
            throw new NotEnoughArgumentsException(ex);
        }
        if (amount < 1) {
            throw new NotEnoughArgumentsException("Not a positive whole number: " + arg);
        }
        return amount;
    }

    /** The argument without the trailing {@code s} stack suffix, which both readers ignore alike. */
    private static String digitsOf(final String arg) {
        return arg.endsWith("s") ? arg.substring(0, arg.length() - 1) : arg;
    }

    /**
     * Get the amount of items to be sold from a player's inventory.
     *
     * @param ess        The Essence instance.
     * @param user       The user attempting to sell the item.
     * @param is         A stack of the item to search the inventory for.
     * @param args       The amount to try to sell.
     * @param isBulkSell Whether or not to try and bulk sell all items.
     * @return The amount of items to sell from the player's inventory.
     * @throws Exception Thrown if trying to sell air or an invalid amount.
     */
    public int getAmount(final IEssence ess, final User user, final ItemStack is, final String[] args, final boolean isBulkSell) throws Exception {
        if (is == null || is.getType() == Material.AIR) {
            throw new TranslatableException("itemSellAir");
        }

        // One reading for both '/sell' and '/worth': absent and '-1' are everything, a typed zero and
        // any other negative are a usage error rather than a silent top-up from the inventory.
        final int requested = amountArgument(args);

        final boolean stack = args.length > 1 && args[1].endsWith("s");
        final boolean requireStack = ess.getSettings().isTradeInStacks(is.getType());

        // Everything is rounded to whole stacks below anyway, so it needs no suffix to be traded in
        // stacks; an explicit count still does.
        if (requireStack && !stack && requested != ALL) {
            throw new TranslatableException("itemMustBeStacked");
        }

        int max = 0;
        // '/sell hand' names the stack in the hand, so that stack is the whole budget: the
        // inventory-wide total is what 'all', 'blocks' and a bare material name sell.
        if (args.length > 0 && args[0].equalsIgnoreCase("hand")) {
            max = is.getAmount();
        } else {
            for (final ItemStack s : Inventories.getInventory(user.getBase(), false)) {
                if (s == null || !s.isSimilar(is)) {
                    continue;
                }
                max += s.getAmount();
            }
        }

        // Everything is already a count of whole items, so only an explicit count becomes stacks.
        int amount = requested;
        if (requested == ALL) {
            amount = max;
        } else if (stack) {
            amount *= is.getType().getMaxStackSize();
        }

        if (requireStack) {
            amount -= amount % is.getType().getMaxStackSize();
        }
        if (amount > max || amount < 1) {
            if (!isBulkSell) {
                user.sendTl("itemNotEnough2");
                user.sendTl("itemNotEnough3");
                throw new TranslatableException("itemNotEnough1");
            } else {
                return amount;
            }
        }

        return amount;
    }

    /**
     * Set the price of an item and save it to the config.
     *
     * @param ess       The Essence instance.
     * @param itemStack A stack of the item to save.
     * @param price     The new price.
     */
    public void setPrice(final IEssence ess, final ItemStack itemStack, final double price) {
        final String itemname = normalize(itemStack.getType().toString());
        // Reuse whatever spelling the file already uses for this item, so a '/setworth' never
        // leaves a second key behind that the lookup would then have to arbitrate between.
        String path = "worth." + this.snapshot.spellings.getOrDefault(itemname, itemname);

        // Spigot 1.13+ throws an exception if a 1.13+ plugin even *attempts* to do set data.
        if (VersionUtil.PRE_FLATTENING && itemStack.getType().getData() == null) {
            // Bukkit-bug: getDurability still contains the correct value, while getData().getData() is 0.
            path = path + "." + itemStack.getDurability();
        }

        final CommentedConfigurationNode root = this.config.getRootNode();
        final CommentedConfigurationNode stored = root.copy();
        this.config.setProperty(path, price);
        try {
            this.config.writeNow();
        } catch (final ConfigurateException refused) {
            root.from(stored);
            throw new IllegalStateException("worth.yml refused the write of " + itemname + "'s price: "
                    + refused.getMessage(), refused);
        }
        this.indexPrices(false);
    }

    /**
     * The config keys that name no material on this server, so they can never price an item.
     *
     * @return The keys exactly as they are spelled in the file.
     */
    Set<String> getUnresolvedKeys() {
        return Collections.unmodifiableSet(this.snapshot.unresolved);
    }

    /**
     * Parses {@code worth.yml} into a candidate without touching the prices the plugin is serving.
     *
     * @return the candidate
     * @throws ConfigCandidateException when the file does not parse, naming file, line and expectation
     */
    public Candidate readCandidate() throws ConfigCandidateException {
        final CommentedConfigurationNode root = this.config.readCandidateOrEmpty();
        return new Candidate(root, index(root));
    }

    /**
     * Makes a candidate this store already parsed the prices the plugin serves, with one assignment so a reader that
     * took the previous set never sees a half-built one.
     *
     * @param candidate what {@link #readCandidate()} returned
     * @return how many values the candidate changed
     */
    public ChangeCounts applyCandidate(final Candidate candidate) {
        final ChangeCounts counts = ConfigDiff.between(this.config.getRootNode(), candidate.root);
        this.config.swap(candidate.root);
        this.snapshot = candidate.snapshot;
        report(candidate.snapshot);
        return counts;
    }

    private void indexPrices(final boolean report) {
        final Snapshot next = index(this.config.getRootNode());
        this.snapshot = next;
        if (report) {
            report(next);
        }
    }

    /** Reads every price in a node into an immutable set, copying the node so a later edit cannot change it. */
    private static Snapshot index(final CommentedConfigurationNode root) {
        final CommentedConfigurationNode copied = root.copy();
        final Map<String, CommentedConfigurationNode> prices = new LinkedHashMap<>();
        final Map<String, String> spellings = new HashMap<>();
        final Set<String> unresolved = new LinkedHashSet<>();
        final Set<String> duplicates = new LinkedHashSet<>();

        final Set<String> materials = materialNames();
        for (final Map.Entry<String, CommentedConfigurationNode> entry
                : ConfigurateUtil.getMap(copied.node("worth")).entrySet()) {
            final String key = entry.getKey();
            final String itemname = normalize(key);
            if (itemname.isEmpty()) {
                continue;
            }
            if (prices.containsKey(itemname)) {
                duplicates.add(key);
                continue;
            }
            prices.put(itemname, entry.getValue());
            spellings.put(itemname, key);
            if (!materials.contains(itemname)) {
                unresolved.add(key);
            }
        }
        return new Snapshot(Collections.unmodifiableMap(prices), Collections.unmodifiableMap(spellings),
                Collections.unmodifiableSet(unresolved), Collections.unmodifiableSet(duplicates));
    }

    /** Says which keys a reload could not use, once, from the set it just published. */
    private static void report(final Snapshot indexed) {
        // The plugin logger drops the parameters of a formatted record, so the text is built here.
        if (!indexed.unresolved.isEmpty()) {
            Essence.getWrappedLogger().warning("worth.yml: " + indexed.unresolved.size()
                    + " entries name no material on this server and never price an item: " + summarize(indexed.unresolved));
        }
        if (!indexed.duplicates.isEmpty()) {
            Essence.getWrappedLogger().warning("worth.yml: " + indexed.duplicates.size()
                    + " entries repeat an earlier spelling of the same item and are ignored: " + summarize(indexed.duplicates));
        }
    }

    private static Set<String> materialNames() {
        final Set<String> names = new HashSet<>();
        for (final Material material : Material.values()) {
            final String name = material.name();
            if (!name.startsWith("LEGACY_")) {
                names.add(normalize(name));
            }
        }
        return names;
    }

    // The material name is the only thing the lookup can build a key from, so the config keys are
    // read in the same shape: case-insensitive and blind to underscores.
    private static String normalize(final String key) {
        return key.trim().toLowerCase(Locale.ENGLISH).replace("_", "");
    }

    private static String summarize(final Collection<String> keys) {
        final List<String> shown = new ArrayList<>();
        for (final String key : keys) {
            if (shown.size() == WARNING_EXAMPLES) {
                break;
            }
            shown.add(key);
        }
        final String list = String.join(", ", shown);
        return keys.size() > shown.size() ? list + ", ... (" + keys.size() + " total)" : list;
    }

    private static BigDecimal unwrap(final CommentedConfigurationNode node) {
        if (node == null || node.virtual()) {
            return UNSET;
        }
        try {
            final BigDecimal value = node.get(BigDecimal.class);
            return value == null ? UNSET : value;
        } catch (final SerializationException ignored) {
            // A section is not a price; the remaining lookups still get their chance at it.
            return UNSET;
        }
    }

    public File getFile() {
        return this.config.getFile();
    }

    /**
     * The live configuration the worth store serves its prices from.
     *
     * @return the configuration
     */
    public EssenceConfiguration getConfig() {
        return this.config;
    }

    @Override
    public void reloadConfig() {
        this.config.load();
        this.indexPrices(true);
    }

    /** One immutable set of prices, built whole and published with a single assignment. */
    private static final class Snapshot {
        private static final Snapshot EMPTY = new Snapshot(Collections.<String, CommentedConfigurationNode>emptyMap(),
                Collections.<String, String>emptyMap(), Collections.<String>emptySet(),
                Collections.<String>emptySet());
        private final Map<String, CommentedConfigurationNode> prices;
        private final Map<String, String> spellings;
        private final Set<String> unresolved;
        private final Set<String> duplicates;

        private Snapshot(final Map<String, CommentedConfigurationNode> prices, final Map<String, String> spellings,
                         final Set<String> unresolved, final Set<String> duplicates) {
            this.prices = prices;
            this.spellings = spellings;
            this.unresolved = unresolved;
            this.duplicates = duplicates;
        }
    }

    /** A parsed {@code worth.yml} and the prices it holds, waiting for the tick that swaps it in. */
    public static final class Candidate {
        private final CommentedConfigurationNode root;
        private final Snapshot snapshot;

        private Candidate(final CommentedConfigurationNode root, final Snapshot snapshot) {
            this.root = root;
            this.snapshot = snapshot;
        }
    }
}
