package dev.essence.core;

import dev.essence.core.commands.Commandsell;
import dev.essence.core.commands.Commandworth;
import dev.essence.core.commands.NotEnoughArgumentsException;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Arrays;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Pins the lookup rules of {@link Worth#getPrice} so the precedence between the different ways of
 * naming a price in {@code worth.yml} cannot change silently.
 * <p>
 * A config key is the material name lowercased with every {@code _} removed, and keys are read in
 * that same form, so {@code diamond_pickaxe}, {@code diamondpickaxe} and {@code DIAMOND_PICKAXE} all
 * address {@link Material#DIAMOND_PICKAXE}.
 * <p>
 * On a flattened (1.13+) server {@code VersionUtil.PRE_FLATTENING} is false, so the durability/data-value
 * lookup at the top of the method is skipped and the remaining lookups run in this order:
 * <ol>
 *   <li>{@code worth.<name>.0}, but only when {@code worth.<name>} is a section that holds exactly one key;</li>
 *   <li>{@code worth.<name>.*};</li>
 *   <li>a scalar {@code worth.<name>};</li>
 *   <li>otherwise there is no price and {@code null} is returned.</li>
 * </ol>
 * Any negative value counts as "unset" (the method uses -1 as its sentinel), while zero is a real price.
 * The returned value is the price of one item: the stack size is never multiplied in.
 * <p>
 * No server is needed for the price lookups themselves, which is why they pass a {@code null}
 * {@link IEssence}: {@code getPrice} never reads that argument.
 */
public class WorthTest {

    @TempDir
    Path dataFolder;

    private ServerMock server;

    @BeforeEach
    public void setUp() {
        server = MockBukkit.mock();
    }

    @AfterEach
    public void tearDown() {
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
    }

    private Worth load(final String... yaml) throws IOException {
        Files.write(dataFolder.resolve("worth.yml"), Arrays.asList(yaml), StandardCharsets.UTF_8);
        return new Worth(dataFolder.toFile());
    }

    private static void assertPrice(final String expected, final BigDecimal actual, final String message) {
        assertNotNull(actual, message);
        assertEquals(0, actual.compareTo(new BigDecimal(expected)), message);
    }

    @Test
    public void scalarValueUnderItemNameIsUsed() throws IOException {
        final Worth worth = load("worth:", "  stone: 1.5", "  bread: 30.0");

        assertPrice("1.5", worth.getPrice(null, new ItemStack(Material.STONE)), "a scalar worth.<name> is the price");
        assertPrice("30.0", worth.getPrice(null, new ItemStack(Material.BREAD)), "a scalar worth.<name> is the price");
    }

    @Test
    public void anySpellingOfTheMaterialNameResolves() throws IOException {
        final Worth worth = load(
                "worth:",
                "  diamondpickaxe: 650.0",
                "  DIAMOND_SWORD: 5.0",
                "  diamond_sword: 6.0");

        assertPrice("650.0", worth.getPrice(null, new ItemStack(Material.DIAMOND_PICKAXE)),
                "the stripped, lowercased material name resolves");
        assertPrice("5.0", worth.getPrice(null, new ItemStack(Material.DIAMOND_SWORD)),
                "an upper-case key resolves as well, and the first spelling of an item is the one that prices it");
    }

    @Test
    public void sectionWithOneKeyIsReadAsMetadataZero() throws IOException {
        final Worth worth = load("worth:", "  oakleaves:", "    '0': 3.25");

        assertPrice("3.25", worth.getPrice(null, new ItemStack(Material.OAK_LEAVES)),
                "a section holding only the '0' key resolves before the wildcard and scalar lookups");
    }

    @Test
    public void wildcardBeatsMetadataZeroWhenTheSectionHasSeveralKeys() throws IOException {
        final Worth worth = load("worth:", "  oaksapling:", "    '0': 2.0", "    '*': 2.5");

        assertPrice("2.5", worth.getPrice(null, new ItemStack(Material.OAK_SAPLING)),
                "with more than one key the '0' entry is skipped, so the wildcard answers for every item");
    }

    @Test
    public void sectionWithOnlyAWildcardFallsThroughToTheWildcard() throws IOException {
        final Worth worth = load("worth:", "  oakleaves:", "    '*': 4.0");

        assertPrice("4.0", worth.getPrice(null, new ItemStack(Material.OAK_LEAVES)),
                "the single-key '0' lookup misses and leaves the wildcard to answer");
    }

    @Test
    public void severalMetadataKeysWithoutWildcardYieldNoPrice() throws IOException {
        final Worth worth = load("worth:", "  oakleaves:", "    '0': 1.0", "    '1': 1.0");

        assertNull(worth.getPrice(null, new ItemStack(Material.OAK_LEAVES)),
                "two data-value keys make the section too wide for the '0' lookup, and no wildcard or scalar is left");
    }

    @Test
    public void unlistedItemHasNoPrice() throws IOException {
        final Worth worth = load("worth:", "  stone: 1.0");

        assertNull(worth.getPrice(null, new ItemStack(Material.DIAMOND)), "an item with no entry has no price");
    }

    @Test
    public void zeroIsARealPrice() throws IOException {
        final Worth worth = load("worth:", "  arrow: 0");

        assertPrice("0", worth.getPrice(null, new ItemStack(Material.ARROW)),
                "zero is returned instead of being treated as an unset entry");
    }

    @Test
    public void negativeValueIsTreatedAsUnset() throws IOException {
        final Worth worth = load("worth:", "  dirt: -1", "  stone: -5.0");

        assertNull(worth.getPrice(null, new ItemStack(Material.DIRT)), "-1 is the sentinel for 'no price'");
        assertNull(worth.getPrice(null, new ItemStack(Material.STONE)), "any negative value is treated as unset");
    }

    @Test
    public void priceDoesNotScaleWithStackAmount() throws IOException {
        final Worth worth = load("worth:", "  diamond: 9.0");

        assertPrice("9.0", worth.getPrice(null, new ItemStack(Material.DIAMOND, 1)), "the price is per item");
        assertPrice("9.0", worth.getPrice(null, new ItemStack(Material.DIAMOND, 64)),
                "a full stack is still priced as one item");
    }

    /**
     * A price the disk refuses has not been set. {@code Worth#setPrice} rebuilt the price index from the config it
     * had not written, so {@code /setworth} answered "Worth value set" over a price the index served and
     * {@code worth.yml} never took: it survived until the next reload and then vanished, and a server whose players
     * had paid the new price had no record of what they were charged.
     *
     * <p>The refusal is the disk's: the file and its folder are made read-only for the call and put back after.</p>
     */
    @Test
    public void aPriceTheFileRefusesIsNotIndexed() throws IOException {
        final Worth worth = this.load("worth:", "  diamond: 1.0");
        final Path file = this.dataFolder.resolve("worth.yml");
        final Set<PosixFilePermission> originalFolder = Files.getPosixFilePermissions(this.dataFolder);
        final Set<PosixFilePermission> originalFile = Files.getPosixFilePermissions(file);
        try {
            Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("r--r--r--"));
            Files.setPosixFilePermissions(this.dataFolder, PosixFilePermissions.fromString("r-xr-xr-x"));
            assertThrows(IllegalStateException.class,
                    () -> worth.setPrice(null, new ItemStack(Material.DIAMOND, 1), 99.0),
                    "a price worth.yml could not take was indexed anyway, so /sell pays it until the next reload");
        } finally {
            Files.setPosixFilePermissions(this.dataFolder, originalFolder);
            Files.setPosixFilePermissions(file, originalFile);
        }

        assertPrice("1.0", worth.getPrice(null, new ItemStack(Material.DIAMOND, 1)),
                "the refused price replaced the price worth.yml holds");
    }

    @Test
    public void shippedDefaultConfigPricesItemsUnderTheirFlattenedNames() throws IOException {
        try (final InputStream resource = WorthTest.class.getResourceAsStream("/worth.yml")) {
            assertNotNull(resource, "the shipped worth.yml is missing from the test classpath");
            Files.copy(resource, dataFolder.resolve("worth.yml"));
        }
        final Worth worth = new Worth(dataFolder.toFile());

        assertPrice("650.0", worth.getPrice(null, new ItemStack(Material.DIAMOND_PICKAXE)),
                "flattened names in the shipped file resolve");
        assertPrice("30.0", worth.getPrice(null, new ItemStack(Material.BREAD)),
                "flattened names in the shipped file resolve");
        assertPrice("2.0", worth.getPrice(null, new ItemStack(Material.OAK_LOG)),
                "the shipped file prices logs under their own flattened keys");
        assertPrice("2.0", worth.getPrice(null, new ItemStack(Material.OAK_SAPLING)),
                "the shipped file prices saplings, with the oak sapling the cheaper one");
    }

    /**
     * The quantity side of {@code /sell}: how many items the command decides to take from an inventory.
     * This half of the class does need the plugin, since it reads the trade-in-stacks setting and the
     * player's inventory.
     */
    @Nested
    class Amount {

        /** A storage slot outside the hotbar, so a bag stack never becomes the held stack. */
        private static final int BAG_SLOT = 10;

        private Essence ess;

        @BeforeEach
        public void loadEssence() {
            Essence.TESTING = true;
            ess = MockBukkit.load(Essence.class);
        }

        /** TESTING fails every permission check, so a test that needs one turns it off and restores it. */
        @AfterEach
        public void restorePermissionOverride() {
            Essence.TESTING = true;
        }

        private Worth worth() throws IOException {
            return WorthTest.this.load("worth: {}");
        }

        private User seller(final int... stackSizes) {
            final PlayerMock player = server.addPlayer("seller");
            for (final int size : stackSizes) {
                player.getInventory().addItem(new ItemStack(Material.DIAMOND, size));
            }
            return ess.getUser(player);
        }

        /**
         * A player holding {@code inHand} diamonds, with {@code inBag} more in a storage slot rather
         * than the hotbar. The bag stack is written by slot so it cannot merge into the held one.
         */
        private User sellerHolding(final int inHand, final int inBag) {
            final PlayerMock player = server.addPlayer("seller");
            if (inBag > 0) {
                player.getInventory().setItem(BAG_SLOT, new ItemStack(Material.DIAMOND, inBag));
            }
            player.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND, inHand));
            return ess.getUser(player);
        }

        private int diamondsHeld(final PlayerMock player) {
            int found = 0;
            for (final ItemStack stack : player.getInventory().getContents()) {
                if (stack != null && stack.getType() == Material.DIAMOND) {
                    found += stack.getAmount();
                }
            }
            return found;
        }

        @Test
        public void amountDefaultsToTheCountInTheInventory() throws Exception {
            final Worth worth = worth();

            assertEquals(5, worth.getAmount(ess, seller(5), new ItemStack(Material.DIAMOND), new String[]{"sell"}, false),
                    "without an explicit amount the whole matching inventory is sold");
        }

        @Test
        public void stackSuffixMultipliesByMaxStackSize() throws Exception {
            final Worth worth = worth();
            final User user = seller(64, 36);

            assertEquals(64, worth.getAmount(ess, user, new ItemStack(Material.DIAMOND), new String[]{"sell", "1s"}, false),
                    "the 's' suffix turns the amount into whole stacks of the material's max stack size");
        }

        @Test
        public void bulkSellReturnsTheRequestedStackCountWithoutCappingAtTheInventory() throws Exception {
            final Worth worth = worth();
            final User user = seller(64, 36);

            assertEquals(192, worth.getAmount(ess, user, new ItemStack(Material.DIAMOND), new String[]{"sell", "3s"}, true),
                    "bulk sell hands back the computed amount even when it is larger than the inventory holds");
        }

        @Test
        public void decimalAmountIsRejected() throws Exception {
            final Worth worth = worth();
            final User user = seller(30);

            assertThrows(NotEnoughArgumentsException.class,
                    () -> worth.getAmount(ess, user, new ItemStack(Material.DIAMOND), new String[]{"sell", "1.5"}, false),
                    "'1.5' is not an item count; stripping the dot would have sold 15");
        }

        @Test
        public void trailingJunkAmountIsRejected() throws Exception {
            final Worth worth = worth();
            final User user = seller(30);

            assertThrows(NotEnoughArgumentsException.class,
                    () -> worth.getAmount(ess, user, new ItemStack(Material.DIAMOND), new String[]{"sell", "1k"}, false),
                    "'1k' is not an item count; dropping the k would have sold 1");
        }

        @Test
        public void digitsSeparatedByJunkAreRejected() throws Exception {
            final Worth worth = worth();
            final User user = seller(64);

            assertThrows(NotEnoughArgumentsException.class,
                    () -> worth.getAmount(ess, user, new ItemStack(Material.DIAMOND), new String[]{"sell", "5x5"}, false),
                    "'5x5' is not an item count; joining the digits would have sold 55");
        }

        @Test
        public void negativeAmountIsRejected() throws Exception {
            final Worth worth = worth();
            final User user = seller(30);

            assertThrows(NotEnoughArgumentsException.class,
                    () -> worth.getAmount(ess, user, new ItemStack(Material.DIAMOND), new String[]{"sell", "-5"}, false),
                    "'-5' is not an item count; the sign used to survive the strip and then be topped up to the inventory");
        }

        @Test
        public void plainIntegerAmountSellsExactlyThatMany() throws Exception {
            final Worth worth = worth();
            final User user = seller(30);

            assertEquals(20, worth.getAmount(ess, user, new ItemStack(Material.DIAMOND), new String[]{"sell", "20"}, false),
                    "a well-formed amount is still read as the number of items it spells");
        }

        @Test
        public void consoleWorthRejectsAMalformedAmount() {
            final Commandworth worthCmd = new Commandworth();
            worthCmd.setEssence(ess);
            final CommandSource source = new CommandSource(ess, server.getConsoleSender());

            assertThrows(NotEnoughArgumentsException.class,
                    () -> worthCmd.run(server, source, "worth", new String[]{"diamond", "1.5"}),
                    "the console form of /worth takes the same strict amount");
        }

        @Test
        public void missingItemIsRejected() throws IOException {
            final Worth worth = worth();
            final User user = seller(1);

            assertThrows(TranslatableException.class,
                    () -> worth.getAmount(ess, user, null, new String[]{"sell"}, false),
                    "a null stack is rejected before any amount is computed");
        }

        @Test
        public void handIsCappedAtTheHeldStack() throws Exception {
            final Worth worth = worth();
            final User user = sellerHolding(1, 30);

            assertEquals(1, worth.getAmount(ess, user, user.getItemInHand(), new String[]{"hand"}, false),
                    "'/sell hand' is bounded by the stack in the hand, not by the rest of the inventory");
        }

        @Test
        public void handCannotAskForMoreThanTheHeldStack() throws Exception {
            final Worth worth = worth();
            final User user = sellerHolding(1, 30);

            assertThrows(TranslatableException.class,
                    () -> worth.getAmount(ess, user, user.getItemInHand(), new String[]{"hand", "5"}, false),
                    "'/sell hand 5' with one in the hand cannot reach into the bag for the other four");
        }

        @Test
        public void handStillHonoursASmallerAmount() throws Exception {
            final Worth worth = worth();
            final User user = sellerHolding(30, 0);

            assertEquals(5, worth.getAmount(ess, user, user.getItemInHand(), new String[]{"hand", "5"}, false),
                    "a smaller amount is taken from the held stack");
        }

        @Test
        public void sellHandTakesOneDiamondAndLeavesTheBagAlone() throws Exception {
            // The command is gated on essence.sell.hand, and the TESTING override denies every node.
            // A permission attachment rather than op(), because op also grants the sell multipliers
            // in config.yml and the payment would no longer be one item's price.
            Essence.TESTING = false;
            final PlayerMock player = server.addPlayer("seller");
            player.addAttachment(ess, "essence.sell.hand", true);
            player.getInventory().setItem(BAG_SLOT, new ItemStack(Material.DIAMOND, 30));
            player.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND, 1));
            final User user = ess.getUser(player);
            final BigDecimal before = user.getMoney();
            final BigDecimal price = ess.getWorth().getPrice(ess, new ItemStack(Material.DIAMOND));
            assertNotNull(price, "the shipped worth.yml prices diamonds, so the sale has something to pay");

            final Commandsell sell = new Commandsell();
            sell.setEssence(ess);
            sell.run(server, user, "sell", new String[]{"hand"});

            assertEquals(30, diamondsHeld(player), "exactly one of the thirty-one diamonds left the inventory");
            final ItemStack bag = player.getInventory().getItem(BAG_SLOT);
            assertNotNull(bag, "the bag stack is still there");
            assertEquals(30, bag.getAmount(), "the bag keeps all thirty, so the sold diamond came from the hand");
            assertPrice(before.add(price).toPlainString(), user.getMoney(), "the player is paid for the one diamond");
        }
    }
}
