package dev.essence.core;

import dev.essence.core.config.ConfigurateUtil;
import dev.essence.core.config.EssenceConfiguration;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.spongepowered.configurate.CommentedConfigurationNode;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Covers how {@link Worth} reads the keys of {@code worth.yml}, which is the other half of the
 * lookup {@code WorthTest} pins: any spelling of a material name prices that material, entries that
 * name nothing are reported once at load time, and the price precedence between the different
 * shapes of an entry is unchanged.
 * <p>
 * A key is normalised the same way the material name is (<code>toLowerCase</code> with every
 * <code>_</code> removed), so {@code diamond_pickaxe}, {@code diamondpickaxe} and
 * {@code DIAMOND_PICKAXE} all resolve to the same item. The file itself is never rewritten.
 * <p>
 * The same rules as {@code WorthTest}: prices come back per item, negatives mean "unset" and zero
 * is a real price. A {@code null} {@link IEssence} is enough because {@code getPrice} never reads it.
 */
public class WorthKeysTest {

    @TempDir
    Path dataFolder;

    private ServerMock server;
    private final List<LogRecord> warnings = new ArrayList<>();
    private Logger logger;
    private Handler handler;

    @BeforeEach
    public void setUp() {
        server = MockBukkit.mock();
        // Both the wrapped Bukkit logger and the plugin logger provider of a loaded plugin end up
        // writing to this logger, so it is the one place a warning can be observed.
        logger = Logger.getLogger("Essence");
        handler = new Handler() {
            @Override
            public void publish(final LogRecord record) {
                warnings.add(record);
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        };
        handler.setLevel(Level.WARNING);
        logger.addHandler(handler);
    }

    @AfterEach
    public void tearDown() {
        logger.removeHandler(handler);
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
    }

    private Worth load(final String... yaml) throws IOException {
        Files.write(dataFolder.resolve("worth.yml"), Arrays.asList(yaml), StandardCharsets.UTF_8);
        return new Worth(dataFolder.toFile());
    }

    private static BigDecimal price(final Worth worth, final Material material) {
        return worth.getPrice(null, new ItemStack(material));
    }

    private static void assertPrice(final String expected, final BigDecimal actual, final String message) {
        assertNotNull(actual, message);
        assertEquals(0, actual.compareTo(new BigDecimal(expected)), message);
    }

    private List<String> warningsMentioning(final String key) {
        final List<String> matches = new ArrayList<>();
        for (final LogRecord record : warnings) {
            if (record.getLevel().intValue() >= Level.WARNING.intValue()
                    && record.getMessage() != null && record.getMessage().contains(key)) {
                matches.add(record.getMessage());
            }
        }
        return matches;
    }

    @Test
    public void everySpellingOfAMaterialNamePricesTheSameItem() throws IOException {
        assertPrice("650.0", price(load("worth:", "  diamond_pickaxe: 650.0"), Material.DIAMOND_PICKAXE),
                "the underscored material name prices the item");
        assertPrice("650.0", price(load("worth:", "  diamondpickaxe: 650.0"), Material.DIAMOND_PICKAXE),
                "the underscore-free spelling prices the item");
        assertPrice("650.0", price(load("worth:", "  DIAMOND_PICKAXE: 650.0"), Material.DIAMOND_PICKAXE),
                "the upper-case spelling prices the item");
    }

    @Test
    public void operatorFileMayMixSpellingsAndKeepsEveryEntry() throws IOException {
        final Worth worth = load(
                "worth:",
                "  oak_log: 2.0",
                "  stone: 2.0",
                "  DIAMOND_PICKAXE: 650.0",
                "  Bread: 30.0",
                "  oak_sapling:",
                "    '0': 2.0",
                "    '*': 2.5");

        assertPrice("2.0", price(worth, Material.OAK_LOG), "a pre-flattening 'oak_log' key still prices OAK_LOG");
        assertPrice("2.0", price(worth, Material.STONE), "an operator's own edit is untouched");
        assertPrice("650.0", price(worth, Material.DIAMOND_PICKAXE), "an upper-case key is read");
        assertPrice("30.0", price(worth, Material.BREAD), "a mixed-case key is read");
        assertPrice("2.5", price(worth, Material.OAK_SAPLING), "a section under a normalised key keeps its precedence");
        assertTrue(worth.getUnresolvedKeys().isEmpty(),
                "every key in this file names a material, so nothing is reported: " + worth.getUnresolvedKeys());
        assertTrue(warnings.isEmpty(), "a file with no unknown or repeated keys logs nothing: " + warnings);
    }

    @Test
    public void keyThatNamesNoMaterialHasNoPriceAndIsReportedOnce() throws IOException {
        final Worth worth = load("worth:", "  notaitem: 5.0", "  stone: 2.0");

        assertNull(price(worth, Material.DIAMOND_PICKAXE), "an unlisted item still has no price");
        assertPrice("2.0", price(worth, Material.STONE), "a known key next to an unknown one still prices");
        assertTrue(worth.getUnresolvedKeys().contains("notaitem"),
                "the unknown key is reported by its spelling in the file: " + worth.getUnresolvedKeys());

        price(worth, Material.STONE);
        price(worth, Material.DIAMOND_PICKAXE);

        final List<String> reported = warningsMentioning("notaitem");
        assertEquals(1, reported.size(), "the unknown key is reported once at load time, not per lookup");
        assertTrue(reported.get(0).contains("1 entries"), "the report counts the unknown keys: " + reported.get(0));
    }

    @Test
    public void duplicateSpellingsKeepTheFirstEntryAndReportTheIgnoredOne() throws IOException {
        final Worth worth = load("worth:", "  oak_log: 2.0", "  OAKLOG: 9.0");

        assertPrice("2.0", price(worth, Material.OAK_LOG), "the first spelling of an item is the one that prices it");
        assertEquals(1, warningsMentioning("OAKLOG").size(),
                "the ignored duplicate is named once so the operator can remove it: " + warnings);
    }

    @Test
    public void precedenceHoldsForANormalisedKey() throws IOException {
        final Worth singleKey = load("worth:", "  OAK_LEAVES:", "    '0': 3.25");
        assertPrice("3.25", price(singleKey, Material.OAK_LEAVES),
                "a section holding one key is read as the price whatever the spelling of the name");

        final Worth wildcard = load("worth:", "  Oak_Sapling:", "    '0': 2.0", "    '*': 2.5");
        assertPrice("2.5", price(wildcard, Material.OAK_SAPLING),
                "with several keys the single-key '0' lookup is skipped and the wildcard answers");

        final Worth wildcardOnly = load("worth:", "  oak_leaves:", "    '*': 4.0");
        assertPrice("4.0", price(wildcardOnly, Material.OAK_LEAVES), "a lone wildcard answers for the item");

        final Worth negative = load("worth:", "  DIAMOND_SWORD: -1");
        assertNull(price(negative, Material.DIAMOND_SWORD), "a negative price is the 'unset' sentinel");

        final Worth zero = load("worth:", "  Arrow: 0");
        assertPrice("0", price(zero, Material.ARROW), "zero is a real price");

        final Worth scalar = load("worth:", "  Diamond: 9.0");
        assertPrice("9.0", price(scalar, Material.DIAMOND), "a scalar entry prices the item");
        assertPrice("9.0", scalar.getPrice(null, new ItemStack(Material.DIAMOND, 64)),
                "the price of one item never scales with a stack");
    }

    @Test
    public void shippedDefaultConfigIsValidYamlWithOneKeyPerItem() throws IOException {
        final Path worthFile = dataFolder.resolve("worth.yml");
        try (final InputStream resource = WorthKeysTest.class.getResourceAsStream("/worth.yml")) {
            assertNotNull(resource, "the shipped worth.yml is missing from the test classpath");
            Files.copy(resource, worthFile);
        }

        // Parsed by the same loader the plugin uses, so a duplicate key or a syntax error fails here
        // rather than being missed by eye: a repeated YAML key collapses and the count comes up short.
        final EssenceConfiguration config = new EssenceConfiguration(worthFile.toFile(), "/worth.yml");
        config.load();
        final Map<String, CommentedConfigurationNode> entries = ConfigurateUtil.getMap(config.getSection("worth"));
        assertEquals(190, entries.size(), "the shipped file holds one entry per priced item");

        final Set<String> normalised = new HashSet<>();
        for (final String key : entries.keySet()) {
            assertTrue(normalised.add(key.trim().toLowerCase(Locale.ENGLISH).replace("_", "")),
                    "no two keys address the same item, but this one repeats an earlier spelling: " + key);
        }
    }

    @Test
    public void shippedDefaultConfigNamesOnlyRealMaterials() throws IOException {
        try (final InputStream resource = WorthKeysTest.class.getResourceAsStream("/worth.yml")) {
            assertNotNull(resource, "the shipped worth.yml is missing from the test classpath");
            Files.copy(resource, dataFolder.resolve("worth.yml"));
        }
        final Worth worth = new Worth(dataFolder.toFile());

        assertPrice("2.0", price(worth, Material.OAK_LOG), "logs are priced under their flattened names");
        assertPrice("20", price(worth, Material.WHITE_WOOL), "wool is priced under its flattened names");
        assertPrice("20", price(worth, Material.BLACK_WOOL), "every wool colour is priced");
        assertPrice("1.0", price(worth, Material.OAK_LEAVES), "leaves are priced instead of resolving to nothing");
        assertPrice("2.0", price(worth, Material.OAK_SAPLING), "the oak sapling keeps the cheaper price");
        assertPrice("2.5", price(worth, Material.SPRUCE_SAPLING), "the other saplings keep the standard price");
        assertPrice("650.0", price(worth, Material.DIAMOND_PICKAXE), "the item names that already survived flattening");
        assertPrice("5.0", price(worth, Material.BRICK), "pre-flattening 'claybrick' became the brick item");
        assertPrice("21.0", price(worth, Material.BRICKS), "pre-flattening 'brick' became the bricks block");
        assertPrice("1.5", price(worth, Material.SMOOTH_STONE_SLAB), "pre-flattening 'step' became the stone slab");

        assertTrue(worth.getUnresolvedKeys().isEmpty(),
                "the shipped file must not name materials that do not exist: " + worth.getUnresolvedKeys());
        assertTrue(warnings.isEmpty(), "a fresh install logs no pricing warning: " + warnings);
    }
}
