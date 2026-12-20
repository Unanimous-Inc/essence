package dev.essence.core;

import dev.essence.core.adventure.AdventureUtil;
import dev.essence.core.config.ConfigCandidateException;
import dev.essence.core.config.ConfigProblem;
import dev.essence.core.config.reload.ChangeCounts;
import dev.essence.legacy.api.IEssence;
import org.jetbrains.annotations.NotNull;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.MalformedURLException;
import java.net.URL;
import java.net.URLConnection;
import java.nio.charset.StandardCharsets;
import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.MissingResourceException;
import java.util.PropertyResourceBundle;
import java.util.ResourceBundle;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.logging.Level;
import java.util.regex.Pattern;

public class I18n implements dev.essence.legacy.api.II18n {
    private static final String MESSAGES = "messages";
    private static final Pattern NODOUBLEMARK = Pattern.compile("''");
    private static volatile ExecutorService BUNDLE_LOADER_EXECUTOR = Executors.newFixedThreadPool(2);
    private static final ResourceBundle NULL_BUNDLE = new ResourceBundle() {
        @SuppressWarnings("NullableProblems")
        public Enumeration<String> getKeys() {
            return null;
        }

        protected Object handleGetObject(final @NotNull String key) {
            return null;
        }
    };
    private static I18n instance;
    private final transient Locale defaultLocale = Locale.getDefault();
    private final transient ResourceBundle defaultBundle;
    private final transient IEssence ess;
    private transient Locale currentLocale = defaultLocale;
    private final transient Map<Locale, ResourceBundle> loadedBundles = new ConcurrentHashMap<>();
    private final transient List<Locale> loadingBundles = new ArrayList<>();
    private transient ResourceBundle localeBundle;
    private final transient Map<Locale, Map<String, MessageFormat>> messageFormatCache = new HashMap<>();
    private final transient Set<String> warnedMissingKeys = ConcurrentHashMap.newKeySet();

    public I18n(final IEssence ess) {
        this.ess = ess;
        defaultBundle = ResourceBundle.getBundle(MESSAGES, Locale.ENGLISH, new UTF8PropertiesControl());
        localeBundle = defaultBundle;
    }

    /**
     * Translates a message using the server's configured locale.
     * @param tlKey The translation key.
     * @param objects Translation parameters, if applicable. Note: by default, these will not be parsed for MiniMessage.
     * @return The translated message.
     * @see AdventureUtil#parsed(String)
     */
    public static String tlLiteral(final String tlKey, final Object... objects) {
        if (instance == null) {
            return "";
        }

        return tlLocale(instance.currentLocale, tlKey, objects);
    }

    /**
     * Translates a message using the provided locale.
     * @param locale The locale to translate the key to.
     * @param tlKey The translation key.
     * @param objects Translation parameters, if applicable. Note: by default, these will not be parsed for MiniMessage.
     * @return The translated message.
     * @see AdventureUtil#parsed(String)
     */
    public static String tlLocale(final Locale locale, final String tlKey, final Object... objects) {
        if (instance == null) {
            return "";
        }
        if (objects.length == 0) {
            return NODOUBLEMARK.matcher(instance.translate(locale, tlKey)).replaceAll("'");
        } else {
            return instance.format(locale, tlKey, objects);
        }
    }

    public static String capitalCase(final String input) {
        return input == null || input.isEmpty() ? input : input.toUpperCase(Locale.ENGLISH).charAt(0) + input.toLowerCase(Locale.ENGLISH).substring(1);
    }

    public void onEnable() {
        instance = this;
    }

    public void onDisable() {
        instance = null;
        shutdownExecutor();
    }

    private static synchronized ExecutorService getExecutor() {
        if (BUNDLE_LOADER_EXECUTOR == null || BUNDLE_LOADER_EXECUTOR.isShutdown() || BUNDLE_LOADER_EXECUTOR.isTerminated()) {
            BUNDLE_LOADER_EXECUTOR = Executors.newFixedThreadPool(2);
        }
        return BUNDLE_LOADER_EXECUTOR;
    }

    private static synchronized void shutdownExecutor() {
        final ExecutorService exec = BUNDLE_LOADER_EXECUTOR;
        if (exec == null) {
            return;
        }
        exec.shutdown();
        try {
            if (!exec.awaitTermination(5, TimeUnit.SECONDS)) {
                exec.shutdownNow();
            }
        } catch (final InterruptedException ignored) {
            exec.shutdownNow();
        }
    }

    @Override
    public Locale getCurrentLocale() {
        return currentLocale;
    }

    /**
     * Returns the {@link ResourceBundle} for the given {@link Locale}, if loaded. If a bundle is requested which is
     * not loaded, it will be loaded asynchronously and the default bundle will be returned in the meantime.
     */
    private ResourceBundle getBundle(final Locale locale) {
        if (loadedBundles.containsKey(locale)) {
            return loadedBundles.get(locale);
        } else {
            synchronized (loadingBundles) {
                if (!loadingBundles.contains(locale)) {
                    loadingBundles.add(locale);
                    getExecutor().submit(() -> {
                        blockingLoadBundle(locale);
                        synchronized (loadingBundles) {
                            loadingBundles.remove(locale);
                        }
                    });
                }
            }
            return defaultBundle;
        }
    }

    public void blockingLoadBundle(final Locale locale) {
        if (!loadedBundles.containsKey(locale)) {
            ResourceBundle bundle;
            try {
                bundle = ResourceBundle.getBundle(MESSAGES, locale, new FileResClassLoader(I18n.class.getClassLoader(), ess), new UTF8PropertiesControl());
            } catch (MissingResourceException ex) {
                try {
                    bundle = ResourceBundle.getBundle(MESSAGES, locale, new UTF8PropertiesControl());
                } catch (MissingResourceException ex2) {
                    bundle = NULL_BUNDLE;
                }
            }

            loadedBundles.put(locale, bundle);
        }
    }

    /**
     * Returns whether a translation key resolves with the server's configured locale.
     * <p>
     * Callers that use a missing key as a sentinel to end a lookup loop should test this instead of relying on
     * {@link #translate(Locale, String)} throwing.
     */
    public static boolean hasKey(final String tlKey) {
        final I18n i18n = instance;
        return i18n != null && i18n.resolve(i18n.currentLocale, tlKey) != null;
    }

    private String translate(final Locale locale, final String string) {
        final String translated = resolve(locale, string);
        return translated == null ? missingKeyPlaceholder(string) : translated;
    }

    private String resolve(final Locale locale, final String string) {
        final String fromLocale = readOrNull(getBundle(locale), string);
        if (fromLocale != null) {
            return fromLocale;
        }

        final String fromLocaleBundle = readOrNull(localeBundle, string);
        if (fromLocaleBundle != null) {
            return fromLocaleBundle;
        }

        if (ess != null && ess.getSettings().isDebug()) {
            ess.getLogger().log(Level.WARNING, String.format("Missing translation key \"%s\" in translation file %s", string, localeBundle.getLocale().toString()));
        }
        return readOrNull(defaultBundle, string);
    }

    /**
     * Reads one key from one bundle, answering {@code null} when the bundle does not define it or defines it with no
     * text at all.
     * <p>
     * A blank line is the one shape a translation file can carry that {@code MessageBundleParityTest} cannot see: the
     * key is there, so parity passes, and the value is nothing, so a caller that took the empty string as a message
     * sends nothing at all instead of the English sentence the base bundle already holds. Treating it as absent lets
     * the lookup fall through to the next bundle, which is what a translator who emptied a line meant.</p>
     *
     * @param bundle the bundle to read
     * @param key    the translation key
     * @return the translated text, or null when this bundle has none to offer
     */
    private String readOrNull(final ResourceBundle bundle, final String key) {
        try {
            final String value = bundle.getString(key);
            return value == null || value.trim().isEmpty() ? null : value;
        } catch (final MissingResourceException absent) {
            return null;
        }
    }

    /**
     * Returns a visible placeholder for a key that is absent from every bundle, warning once per key so a missing
     * message degrades into bracketed text instead of failing the command that asked for it.
     */
    private String missingKeyPlaceholder(final String string) {
        if (warnedMissingKeys.add(string) && ess != null) {
            ess.getLogger().log(Level.WARNING, String.format("Missing translation key \"%s\" in every messages bundle; using \"[%s]\" instead", string, string));
        }
        return "[" + string + "]";
    }

    private String format(final Locale locale, final String string, final Object... objects) {
        String format = translate(locale, string);

        MessageFormat messageFormat = messageFormatCache.computeIfAbsent(locale, l -> new HashMap<>()).get(format);
        if (messageFormat == null) {
            try {
                messageFormat = new MessageFormat(format);
            } catch (final IllegalArgumentException e) {
                ess.getLogger().log(Level.SEVERE, "Invalid Translation key for '" + string + "': " + e.getMessage());
                format = format.replaceAll("\\{(\\D*?)}", "\\[$1\\]");
                messageFormat = new MessageFormat(format);
            }
            messageFormatCache.get(locale).put(format, messageFormat);
        }

        final Object[] processedArgs = mutateArgs(objects, arg -> {
            if (arg instanceof AdventureUtil.ParsedPlaceholder) {
                return arg.toString();
            }
            return ess.getAdventureFacet().legacyToMini(ess.getAdventureFacet().escapeTags(arg.toString()));
        });

        return messageFormat.format(processedArgs).replace(' ', ' '); // replace nbsp with a space
    }

    public static Object[] mutateArgs(final Object[] objects, final Function<Object, String> mutator) {
        final Object[] args = new Object[objects.length];
        for (int i = 0; i < objects.length; i++) {
            final Object object = objects[i];
            // MessageFormat will format these itself, troll face.
            if (object instanceof Number || object instanceof Date || object == null) {
                args[i] = object;
                continue;
            }

            args[i] = mutator.apply(object);
        }
        return args;
    }

    public void updateLocale(final String loc) {
        if (loc != null && !loc.isEmpty()) {
            currentLocale = getLocale(loc);
        }
        ResourceBundle.clearCache();
        loadedBundles.clear();
        messageFormatCache.clear();
        ess.getLogger().log(Level.INFO, String.format("Using locale %s", currentLocale.toString()));

        try {
            localeBundle = ResourceBundle.getBundle(MESSAGES, currentLocale, new UTF8PropertiesControl());
        } catch (final MissingResourceException ex) {
            localeBundle = NULL_BUNDLE;
        }
    }

    public static Locale getLocale(final String loc) {
        if (loc == null || loc.isEmpty()) {
            return instance.currentLocale;
        }
        final String[] parts = loc.split("[_.]");
        if (parts.length == 1) {
            return new Locale(parts[0]);
        }
        if (parts.length == 2) {
            return new Locale(parts[0], parts[1]);
        }
        if (parts.length == 3) {
            return new Locale(parts[0], parts[1], parts[2]);
        }
        return instance.currentLocale;
    }

    /**
     * Reads every message file the plugin would load into a candidate bundle set, leaving the bundles the plugin is
     * serving untouched.
     *
     * <p>The files in the plugin's {@code messages} folder are parsed as UTF-8 properties first, so a malformed escape
     * is refused by file rather than thrown from inside a {@link ResourceBundle} the first time a message is asked
     * for. The bundles are then built for the current locale, English and every locale already loaded, with the same
     * lookup the running plugin uses.</p>
     *
     * @return the candidate
     * @throws ConfigCandidateException when a message file does not parse as properties
     */
    public MessageCandidate readCandidate() throws ConfigCandidateException {
        final List<ConfigProblem> problems = new ArrayList<>();
        final File messagesFolder = new File(this.ess.getDataFolder(), "messages");
        final File[] overrides = messagesFolder.listFiles();
        if (overrides != null) {
            for (final File override : overrides) {
                if (!override.isFile() || !override.getName().startsWith(MESSAGES) || !override.getName().endsWith(".properties")) {
                    continue;
                }
                try (InputStream in = new FileInputStream(override)) {
                    new Properties().load(new InputStreamReader(in, StandardCharsets.UTF_8));
                } catch (final IOException | IllegalArgumentException unreadable) {
                    problems.add(ConfigProblem.of(override, null, "a properties file", String.valueOf(unreadable.getMessage())));
                }
            }
        }

        final Set<Locale> locales = new HashSet<>(this.loadedBundles.keySet());
        locales.add(this.currentLocale);
        locales.add(Locale.ENGLISH);
        final Map<Locale, ResourceBundle> bundles = new HashMap<>();
        for (final Locale locale : locales) {
            final ResourceBundle bundle = this.bundleFor(locale, messagesFolder, problems);
            if (bundle != null) {
                bundles.put(locale, bundle);
            }
        }
        if (!problems.isEmpty()) {
            throw new ConfigCandidateException(problems);
        }
        return new MessageCandidate(bundles, bundles.get(this.currentLocale));
    }

    /**
     * Loads one locale exactly as the running plugin does: a file in the plugin's {@code messages} folder wins, and a
     * locale with no override falls back to the bundle in the jar rather than to English.
     *
     * @param locale the locale to load
     * @param messagesFolder the plugin's messages folder
     * @param problems where a locale that neither source has is reported
     * @return the bundle, or null when neither source has the locale
     */
    private ResourceBundle bundleFor(final Locale locale, final File messagesFolder, final List<ConfigProblem> problems) {
        try {
            return ResourceBundle.getBundle(MESSAGES, locale,
                    new FileResClassLoader(I18n.class.getClassLoader(), this.ess), new UTF8PropertiesControl());
        } catch (final MissingResourceException noOverride) {
            try {
                return ResourceBundle.getBundle(MESSAGES, locale, new UTF8PropertiesControl());
            } catch (final MissingResourceException noBundle) {
                problems.add(ConfigProblem.of(new File(messagesFolder, MESSAGES + '_' + locale + ".properties"),
                        null, "a messages file for this locale", "no file in the plugin folder or the jar"));
                return null;
            }
        }
    }

    /**
     * Makes a candidate this class already validated the bundles the plugin is serving.
     *
     * @param candidate what {@link #readCandidate()} returned
     * @return how many keys of the current locale the candidate changed
     */
    public ChangeCounts applyCandidate(final MessageCandidate candidate) {
        final ChangeCounts counts = diff(this.localeBundle, candidate.current);
        this.loadedBundles.clear();
        this.loadedBundles.putAll(candidate.bundles);
        this.localeBundle = candidate.current == null ? NULL_BUNDLE : candidate.current;
        this.messageFormatCache.clear();
        return counts;
    }

    private static ChangeCounts diff(final ResourceBundle before, final ResourceBundle after) {
        final Set<String> oldKeys = keysOf(before);
        final Set<String> newKeys = keysOf(after);
        int added = 0;
        int changed = 0;
        int removed = 0;
        for (final String key : newKeys) {
            if (!oldKeys.contains(key)) {
                added++;
            } else if (!valueOf(after, key).equals(valueOf(before, key))) {
                changed++;
            }
        }
        for (final String key : oldKeys) {
            if (!newKeys.contains(key)) {
                removed++;
            }
        }
        return ChangeCounts.of(added, changed, removed);
    }

    private static Set<String> keysOf(final ResourceBundle bundle) {
        if (bundle == null || bundle == NULL_BUNDLE) {
            return Collections.emptySet();
        }
        return bundle.keySet();
    }

    private static String valueOf(final ResourceBundle bundle, final String key) {
        try {
            final String value = bundle.getString(key);
            return value == null ? "" : value;
        } catch (final MissingResourceException missing) {
            return "";
        }
    }

    /** A parsed, validated set of message bundles waiting for the tick that swaps it in. */
    public static final class MessageCandidate {
        private final Map<Locale, ResourceBundle> bundles;
        private final ResourceBundle current;

        private MessageCandidate(final Map<Locale, ResourceBundle> bundles, final ResourceBundle current) {
            this.bundles = bundles;
            this.current = current;
        }
    }

    /**
     * Attempts to load properties files from the plugin directory before falling back to the jar.
     */
    private static class FileResClassLoader extends ClassLoader {
        private final transient File messagesFolder;

        FileResClassLoader(final ClassLoader classLoader, final IEssence ess) {
            super(classLoader);
            this.messagesFolder = new File(ess.getDataFolder(), "messages");
            //noinspection ResultOfMethodCallIgnored
            this.messagesFolder.mkdirs();
        }

        @Override
        public URL getResource(final String string) {
            final File file = new File(messagesFolder, string);
            if (file.exists()) {
                try {
                    return file.toURI().toURL();
                } catch (final MalformedURLException ignored) {
                }
            }
            return null;
        }

        @Override
        public InputStream getResourceAsStream(final String string) {
            final File file = new File(messagesFolder, string);
            if (file.exists()) {
                try {
                    return new FileInputStream(file);
                } catch (final FileNotFoundException ignored) {
                }
            }
            return null;
        }
    }

    /**
     * Reads .properties files as UTF-8 instead of ISO-8859-1, which is the default on Java 8/below.
     * Java 9 fixes this by defaulting to UTF-8 for .properties files.
     */
    private static final class UTF8PropertiesControl extends ResourceBundle.Control {
        public ResourceBundle newBundle(final String baseName, final Locale locale, final String format, final ClassLoader loader, final boolean reload) throws IOException {
            final String resourceName = toResourceName(toBundleName(baseName, locale), "properties");
            ResourceBundle bundle = null;
            InputStream stream = null;
            if (reload) {
                final URL url = loader.getResource(resourceName);
                if (url != null) {
                    final URLConnection connection = url.openConnection();
                    if (connection != null) {
                        connection.setUseCaches(false);
                        stream = connection.getInputStream();
                    }
                }
            } else {
                stream = loader.getResourceAsStream(resourceName);
            }
            if (stream != null) {
                try {
                    // use UTF-8 here, this is the important bit
                    bundle = new PropertyResourceBundle(new InputStreamReader(stream, StandardCharsets.UTF_8));
                } finally {
                    stream.close();
                }
            }
            return bundle;
        }

        @Override
        public Locale getFallbackLocale(String baseName, Locale locale) {
            if (baseName == null || locale == null) {
                throw new NullPointerException();
            }
            return null;
        }
    }
}
