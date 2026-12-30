package dev.essence.core.commands.essence;

import dev.essence.core.CommandSource;
import dev.essence.core.commands.EssenceTreeNode;
import dev.essence.core.economy.EconomyLayer;
import dev.essence.core.economy.EconomyLayers;
import dev.essence.core.utils.CommandMapUtil;
import dev.essence.core.utils.DateUtil;
import dev.essence.core.utils.PasteUtil;
import dev.essence.core.utils.PrimaryThread;
import dev.essence.core.utils.VersionUtil;
import com.google.common.collect.Lists;
import com.google.gson.JsonArray;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import dev.essence.legacy.provider.KnownCommandsProvider;
import dev.essence.legacy.provider.OnlineModeProvider;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginDescriptionFile;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import static dev.essence.core.I18n.tlLiteral;

public class DumpCommand extends EssenceTreeNode {

    @Override
    public String usageArguments() {
        return "[all] [config] [discord] [kits] [log]";
    }

    @Override
    protected List<String> permissions() {
        return Collections.singletonList("essence.essence.dump");
    }

    public DumpCommand() {
        super("dump");
    }

    @Override
    protected void run(CommandSource sender, String commandLabel, String[] args) throws Exception {
        if (!sender.isAuthorized("essence.essence.dump")) {
            sender.sendTl("noPerm", "essence.essence.dump");
            return;
        }

        sender.sendTl("dumpCreating");

        final JsonObject dump = new JsonObject();

        final JsonObject meta = new JsonObject();
        meta.addProperty("timestamp", Instant.now().toEpochMilli());
        meta.addProperty("sender", sender.getPlayer() != null ? sender.getPlayer().getName() : null);
        meta.addProperty("senderUuid", sender.getPlayer() != null ? sender.getPlayer().getUniqueId().toString() : null);
        dump.add("meta", meta);

        final JsonObject serverData = new JsonObject();
        serverData.addProperty("bukkit-version", Bukkit.getBukkitVersion());
        serverData.addProperty("server-version", Bukkit.getVersion());
        serverData.addProperty("server-brand", Bukkit.getName());
        serverData.addProperty("online-mode", ess.provider(OnlineModeProvider.class).getOnlineModeString());
        final JsonObject supportStatus = new JsonObject();
        final VersionUtil.SupportStatus status = VersionUtil.getServerSupportStatus();
        supportStatus.addProperty("status", status.name());
        supportStatus.addProperty("supported", status.isSupported());
        supportStatus.addProperty("trigger", VersionUtil.getSupportStatusClass());
        serverData.add("support-status", supportStatus);
        dump.add("server-data", serverData);

        final JsonObject environment = new JsonObject();
        environment.addProperty("java-version", System.getProperty("java.version"));
        environment.addProperty("operating-system", System.getProperty("os.name"));
        environment.addProperty("uptime", DateUtil.formatDateDiff(ManagementFactory.getRuntimeMXBean().getStartTime()));
        environment.addProperty("allocated-memory", (Runtime.getRuntime().totalMemory() / 1024 / 1024) + "MB");
        dump.add("environment", environment);

        final JsonObject essData = new JsonObject();
        essData.addProperty("version", ess.getDescription().getVersion());
        final JsonObject updateData = new JsonObject();
        updateData.addProperty("id", ess.getUpdateChecker().getVersionIdentifier());
        updateData.addProperty("branch", ess.getUpdateChecker().getVersionBranch());
        updateData.addProperty("dev", ess.getUpdateChecker().isDevBuild());
        essData.add("update-data", updateData);
        final JsonObject econLayer = new JsonObject();
        econLayer.addProperty("enabled", !ess.getSettings().isEcoDisabled());
        econLayer.addProperty("selected-layer", EconomyLayers.isLayerSelected());
        final EconomyLayer layer = EconomyLayers.getSelectedLayer();
        econLayer.addProperty("name", layer == null ? "null" : layer.getName());
        econLayer.addProperty("layer-version", layer == null ? "null" : layer.getPluginVersion());
        econLayer.addProperty("backend-name", layer == null ? "null" : layer.getBackendName());
        essData.add("economy-layer", econLayer);
        final JsonArray addons = new JsonArray();
        final JsonArray plugins = new JsonArray();
        final ArrayList<Plugin> alphabetical = new ArrayList<>();
        Collections.addAll(alphabetical, Bukkit.getPluginManager().getPlugins());
        alphabetical.sort(Comparator.comparing(o -> o.getName().toUpperCase(Locale.ENGLISH)));
        for (final Plugin plugin : alphabetical) {
            final JsonObject pluginData = new JsonObject();
            final PluginDescriptionFile info = plugin.getDescription();
            final String name = info.getName();

            pluginData.addProperty("name", name);
            pluginData.addProperty("version", info.getVersion());
            pluginData.addProperty("description", info.getDescription());
            pluginData.addProperty("main", info.getMain());
            pluginData.addProperty("enabled", plugin.isEnabled());
            pluginData.addProperty("official", plugin == ess || VersionUtil.officialPlugins.contains(name));
            pluginData.addProperty("unsupported", VersionUtil.warnPlugins.contains(name));

            final JsonArray authors = new JsonArray();
            for (final String author : info.getAuthors()) {
                authors.add(author == null ? JsonNull.INSTANCE : new JsonPrimitive(author));
            }
            pluginData.add("authors", authors);

            if (name.startsWith("Essence") && !name.equals("Essence")) {
                addons.add(pluginData);
            }
            plugins.add(pluginData);
        }
        essData.add("addons", addons);
        dump.add("ess-data", essData);
        dump.add("plugins", plugins);

        final List<PasteUtil.PasteFile> files = new ArrayList<>();
        files.add(new PasteUtil.PasteFile("dump.json", dump.toString()));

        final Plugin essDiscord = Bukkit.getPluginManager().getPlugin("EssenceDiscord");

        final Map<String, Command> knownCommandsCopy = new HashMap<>(ess.provider(KnownCommandsProvider.class).getKnownCommands());
        final Map<String, String> disabledCommandsCopy = new HashMap<>(ess.getAlternativeCommandsHandler().disabledCommands());

        // Further operations will be heavy IO
        ess.runTaskAsynchronously(() -> {
            boolean config = false;
            boolean discord = false;
            boolean kits = false;
            boolean log = false;
            boolean worth = false;
            boolean tpr = false;
            boolean commands = false;
            for (final String arg : args) {
                if (arg.equals("*") || arg.equalsIgnoreCase("all")) {
                    config = true;
                    discord = true;
                    kits = true;
                    log = true;
                    worth = true;
                    tpr = true;
                    commands = true;
                    break;
                } else if (arg.equalsIgnoreCase("config")) {
                    config = true;
                } else if (arg.equalsIgnoreCase("discord")) {
                    discord = true;
                } else if (arg.equalsIgnoreCase("kits")) {
                    kits = true;
                } else if (arg.equalsIgnoreCase("log")) {
                    log = true;
                } else if (arg.equalsIgnoreCase("worth")) {
                    worth = true;
                } else if (arg.equalsIgnoreCase("tpr")) {
                    tpr = true;
                } else if (arg.equalsIgnoreCase("commands")) {
                    commands = true;
                }
            }

            if (config) {
                try {
                    files.add(new PasteUtil.PasteFile("config.yml", new String(Files.readAllBytes(ess.getSettings().getConfigFile().toPath()), StandardCharsets.UTF_8)));
                } catch (IOException e) {
                    this.answerLater(sender, "dumpErrorUpload", "config.yml", e.getMessage());
                }
            }

            if (discord && essDiscord != null) {
                try {
                    files.add(new PasteUtil.PasteFile("discord-config.yml",
                            new String(Files.readAllBytes(essDiscord.getDataFolder().toPath().resolve("config.yml")), StandardCharsets.UTF_8)
                                    .replaceAll("[A-Za-z\\d]{24}\\.[\\w-]{6}\\.[\\w-]{27}", "<censored token>")));
                } catch (IOException e) {
                    this.answerLater(sender, "dumpErrorUpload", "discord-config.yml", e.getMessage());
                }

                try {
                    files.add(new PasteUtil.PasteFile("discord-link-config.yml",
                            new String(Files.readAllBytes(essDiscord.getDataFolder().toPath().resolve("discordlink.yml")), StandardCharsets.UTF_8)));
                } catch (IOException e) {
                    this.answerLater(sender, "dumpErrorUpload", "discord-link-config.yml", e.getMessage());
                }
            }

            if (kits) {
                try {
                    files.add(new PasteUtil.PasteFile("kits.yml", new String(Files.readAllBytes(ess.getKits().getFile().toPath()), StandardCharsets.UTF_8)));
                } catch (IOException e) {
                    this.answerLater(sender, "dumpErrorUpload", "kits.yml", e.getMessage());
                }
            }

            if (log) {
                try {
                    files.add(new PasteUtil.PasteFile("latest.log", new String(Files.readAllBytes(Paths.get("logs", "latest.log")), StandardCharsets.UTF_8)
                            .replaceAll("(?m)^\\[\\d\\d:\\d\\d:\\d\\d] \\[.+/(?:DEBUG|TRACE)]: .+\\s(?:[A-Za-z.]+:.+\\s(?:\\t.+\\s)*)?\\s*(?:\"[A-Za-z]+\" : .+[\\s}\\]]+)*", "")
                            .replaceAll("(?:[0-9]{1,3}\\.){3}[0-9]{1,3}", "<censored ip address>")));
                } catch (IOException e) {
                    this.answerLater(sender, "dumpErrorUpload", "latest.log", e.getMessage());
                }
            }

            if (worth) {
                try {
                    files.add(new PasteUtil.PasteFile("worth.yml", new String(Files.readAllBytes(ess.getWorth().getFile().toPath()), StandardCharsets.UTF_8)));
                } catch (IOException e) {
                    this.answerLater(sender, "dumpErrorUpload", "worth.yml", e.getMessage());
                }
            }

            if (tpr) {
                try {
                    files.add(new PasteUtil.PasteFile("tpr.yml", new String(Files.readAllBytes(ess.getRandomTeleport().getFile().toPath()), StandardCharsets.UTF_8)));
                } catch (IOException e) {
                    this.answerLater(sender, "dumpErrorUpload", "tpr.yml", e.getMessage());
                }
            }

            if (commands) {
                try {
                    files.add(new PasteUtil.PasteFile("commands.yml", new String(Files.readAllBytes(Paths.get("commands.yml")), StandardCharsets.UTF_8)));
                    files.add(new PasteUtil.PasteFile("commandmap.json", CommandMapUtil.toJsonPretty(ess, knownCommandsCopy)));
                    files.add(new PasteUtil.PasteFile("commandoverride.json", disabledCommandsCopy.toString()));
                } catch (IOException e) {
                    this.answerLater(sender, "dumpErrorUpload", "commands.yml", e.getMessage());
                }
            }

            final CompletableFuture<PasteUtil.PasteResult> future = PasteUtil.createPaste(files);
            future.thenAccept(result -> {
                if (result != null) {
                    // pastes.dev is where the dump actually lives, so link straight at it.
                    final String dumpUrl = result.getPasteUrl();
                    this.answerLater(sender, "dumpUrl", dumpUrl);
                    // pastes.dev doesn't support deletion keys
                    //sender.sendTl("dumpDeleteKey", result.getDeletionKey());
                    if (sender.isPlayer()) {
                        ess.getLogger().info(ess.getAdventureFacet().miniToLegacy(tlLiteral("dumpConsoleUrl", dumpUrl)));
                        // pastes.dev doesn't support deletion keys
                        //ess.getLogger().info(AdventureUtil.miniToLegacy(tlLiteral("dumpDeleteKey", result.getDeletionKey())));
                    }
                }
                files.clear();
            });
            future.exceptionally(throwable -> {
                this.answerLater(sender, "dumpError", throwable.getMessage());
                return null;
            });
        });
    }

    /**
     * Answers the sender from the primary thread.
     *
     * <p>This command builds its reply on a worker, and the paste reply on the HTTP executor, so the line naming the
     * dump would otherwise be written to the sender's connection from a thread that does not own it.</p>
     *
     * @param sender the sender waiting for the answer
     * @param key the message key to send
     * @param args the arguments for the message
     */
    private void answerLater(final CommandSource sender, final String key, final Object... args) {
        PrimaryThread.run(this.ess, () -> sender.sendTl(key, args));
    }

    @Override
    protected List<String> tabComplete(CommandSource sender, String commandLabel, String[] args) {
        final List<String> list = Lists.newArrayList("config", "kits", "log", "discord", "worth", "tpr", "commands", "all");
        for (String arg : args) {
            if (arg.equals("*") || arg.equalsIgnoreCase("all")) {
                list.clear();
                return list;
            }
            list.remove(arg.toLowerCase(Locale.ENGLISH));
        }
        return list;
    }
}
