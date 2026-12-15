package dev.essence.core.config;

import dev.essence.core.Essence;
import org.spongepowered.configurate.CommentedConfigurationNode;
import org.spongepowered.configurate.serialize.SerializationException;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.logging.Level;

public final class ConfigurateUtil {
    private ConfigurateUtil() {
    }

    public static Set<String> getRootNodeKeys(final EssenceConfiguration config) {
        return getKeys(config.getRootNode());
    }

    public static Set<String> getKeys(final CommentedConfigurationNode node) {
        if (node == null || !node.isMap()) {
            return Collections.emptySet();
        }

        final Set<String> keys = new LinkedHashSet<>();
        for (Object obj : node.childrenMap().keySet()) {
            keys.add(String.valueOf(obj));
        }
        return keys;
    }

    public static Map<String, CommentedConfigurationNode> getMap(final CommentedConfigurationNode node) {
        if (node == null || !node.isMap()) {
            return Collections.emptyMap();
        }

        final Map<String, CommentedConfigurationNode> map = new LinkedHashMap<>();
        for (Map.Entry<Object, CommentedConfigurationNode> entry : node.childrenMap().entrySet()) {
            map.put(String.valueOf(entry.getKey()), entry.getValue());
        }
        return map;
    }

    public static Map<String, Object> getRawMap(final EssenceConfiguration config, final String key) {
        if (config == null || key == null) {
            return Collections.emptyMap();
        }
        return getRawMap(config.getSection(key));
    }

    public static Map<String, Object> getRawMap(final CommentedConfigurationNode node) {
        if (node == null || !node.isMap()) {
            return Collections.emptyMap();
        }

        final Map<String, Object> map = new LinkedHashMap<>();
        for (Map.Entry<Object, CommentedConfigurationNode> entry : node.childrenMap().entrySet()) {
            map.put(String.valueOf(entry.getKey()), entry.getValue().raw());
        }
        return map;
    }

    public static List<Map<?, ?>> getMapList(final CommentedConfigurationNode node) {
        List<?> list = null;
        try {
            list = node.getList(Object.class);
        } catch (SerializationException ignored) {
        }
        final List<Map<?, ?>> result = new ArrayList<>();

        if (list == null) {
            return result;
        }

        for (Object object : list) {
            if (object instanceof Map) {
                result.add((Map<?, ?>) object);
            }
        }
        return result;
    }

    public static BigDecimal toBigDecimal(final String input, final BigDecimal def) {
        if (input == null || input.isEmpty()) {
            return def;
        }

        try {
            return new BigDecimal(input, MathContext.DECIMAL128);
        } catch (final NumberFormatException | ArithmeticException e) {
            return def;
        }
    }

    public static boolean isDouble(final CommentedConfigurationNode node) {
        return node != null && node.raw() instanceof Double;
    }

    public static boolean isInt(final CommentedConfigurationNode node) {
        return node != null && node.raw() instanceof Integer;
    }

    public static boolean isString(final CommentedConfigurationNode node) {
        return node != null && node.raw() instanceof String;
    }

    /**
     * Removes the child of {@code section} whose key equals {@code key} ignoring case, and returns whether that child
     * was there.
     *
     * <p>The path walk is case-sensitive, so a section a hand-edited file spells {@code Steve:} has no child
     * {@code steve}: {@code section.node("steve")} resolves to a virtual node, removing it changes nothing, and the
     * save that follows writes the entry back. The key as the file spells it can only come from the section itself.</p>
     *
     * @param section the section the entry lives in, or null when the store has no such section
     * @param key the entry name, in whatever case the caller holds it
     * @return true if an entry of that name was removed
     */
    public static boolean removeChild(final CommentedConfigurationNode section, final String key) {
        if (section == null || !section.isMap() || key == null) {
            return false;
        }
        for (final Object childKey : section.childrenMap().keySet()) {
            if (!String.valueOf(childKey).equalsIgnoreCase(key)) {
                continue;
            }
            try {
                section.node(childKey).set(null);
                return true;
            } catch (final SerializationException ex) {
                Essence.getWrappedLogger().log(Level.SEVERE, ex.getMessage(), ex);
                return false;
            }
        }
        return false;
    }
}
