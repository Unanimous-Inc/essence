package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.User;
import dev.essence.core.craftbukkit.Inventories;
import dev.essence.core.utils.DateUtil;
import dev.essence.core.utils.PasteUtil;
import dev.essence.core.utils.PrimaryThread;
import dev.essence.legacy.api.TranslatableException;
import dev.essence.legacy.provider.SerializationProvider;
import org.bukkit.Material;
import org.bukkit.Server;
import org.bukkit.inventory.ItemStack;
import org.spongepowered.configurate.ConfigurationNode;
import org.spongepowered.configurate.yaml.NodeStyle;
import org.spongepowered.configurate.yaml.YamlConfigurationLoader;
import org.yaml.snakeyaml.external.biz.base64Coder.Base64Coder;

import java.io.BufferedWriter;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;

import static dev.essence.core.I18n.tlLiteral;

public class Commandcreatekit extends EssenceCommand {
    public Commandcreatekit() {
        super("createkit");
    }

    // /createkit <name> <delay>
    @Override
    public void run(final Server server, final User user, final String commandLabel, final String[] args) throws Exception {
        if (args.length != 2) {
            throw new NotEnoughArgumentsException();
        }

        // Command handler will auto fail if this fails.
        final long delay;
        try {
            delay = Long.parseLong(args[1]);
        } catch (final NumberFormatException ex) {
            // A delay that is not a number is the command's own argument refusal: the exception escaping to the
            // dispatcher logged a WARNING and filed a Sentry event for every typo.
            throw new NotEnoughArgumentsException(ex);
        }
        if (delay < 0) {
            // The delay is the number of seconds before the kit may be claimed again, so a negative one is
            // not a duration; the usage line is the answer to it.
            throw new NotEnoughArgumentsException();
        }
        final String kitname = args[0];
        final ItemStack[] items = Inventories.getInventory(user.getBase(), true);
        final List<String> list = new ArrayList<>();

        final SerializationProvider serializationProvider = ess.provider(SerializationProvider.class);
        boolean useSerializationProvider = ess.getSettings().isUseBetterKits();

        if (useSerializationProvider && serializationProvider == null) {
            ess.showError(user.getSource(), new TranslatableException("createKitUnsupported"), commandLabel);
            useSerializationProvider = false;
        }

        for (int i = 0; i < items.length; i++) {
            final ItemStack is = items[i];
            if (is != null && is.getType() != null && is.getType() != Material.AIR) {
                final String serialized;
                if (useSerializationProvider) {
                    serialized = "slot:" + i + " @" + Base64Coder.encodeLines(serializationProvider.serializeItem(is));
                } else {
                    serialized = "slot:" + i + " " + ess.getItemDb().serialize(is);
                }
                list.add(serialized);
            }
        }
        // Some users might want to directly write to config knowing the consequences. *shrug*
        if (!ess.getSettings().isPastebinCreateKit()) {
            // The write below replaces every item in a kit of that name, and the reply said it had created one, so a
            // typo in a name destroyed a kit nobody asked to touch. Overwriting is asked for by deleting the kit first.
            // Kits#addKit lowercases the name before it writes and the store keys kits lowercased, while Kits#getKit
            // normalises only the separators: asking with the sender's own spelling found no kit under "MyKit" and the
            // write found "mykit", so the collision is asked for in the spelling the store holds.
            if (ess.getKits().getKit(kitname.toLowerCase(Locale.ENGLISH)) != null) {
                throw new TranslatableException("kitAlreadyExists", kitname);
            }
            try {
                ess.getKits().addKit(kitname, list, delay);
            } catch (final IllegalStateException refused) {
                // kits.yml did not take the kit, so it was not created: "Created kit" over a kit the next start
                // drops leaves the builder believing in a kit nobody can claim.
                ess.getLogger().log(Level.WARNING, "Could not write kit '" + kitname + "' to kits.yml, so it was not created: "
                        + refused.getMessage(), refused);
                throw new TranslatableException(refused, "errorWithMessage", refused.getMessage());
            }
            user.sendTl("createdKit", kitname, list.size(), delay);
        } else {
            uploadPaste(user.getSource(), kitname, delay, list);
        }
    }

    private void uploadPaste(final CommandSource sender, final String kitName, final long delay, final List<String> list) {
        ess.runTaskAsynchronously(() -> {
            try {
                final StringWriter sw = new StringWriter();
                final YamlConfigurationLoader loader = YamlConfigurationLoader.builder().sink(() -> new BufferedWriter(sw)).indent(2).nodeStyle(NodeStyle.BLOCK).build();

                final ConfigurationNode config = loader.createNode();
                config.node("kits", kitName, "delay").set(delay);
                config.node("kits", kitName, "items").set(list);

                sw.append("# Copy the kit code below into the kits section in your config.yml file\n");
                loader.save(config);

                final String fileContents = sw.toString();

                final CompletableFuture<PasteUtil.PasteResult> future = PasteUtil.createPaste(Collections.singletonList(new PasteUtil.PasteFile("kit_" + kitName + ".yml", fileContents)));
                future.thenAccept(result -> {
                    if (result != null) {
                        final String separator = tlLiteral("createKitSeparator");
                        final String delayFormat = delay <= 0 ? "0" : DateUtil.formatDateDiff(System.currentTimeMillis() + (delay * 1000));
                        // The paste resolves on PasteUtil's own executor, and these lines go to the sender's
                        // connection, which belongs to the primary thread.
                        PrimaryThread.run(ess, () -> {
                            sender.sendMessage(separator);
                            sender.sendTl("createKitSuccess", kitName, delayFormat, result.getPasteUrl());
                            sender.sendMessage(separator);
                        });
                        if (ess.getSettings().isDebug()) {
                            ess.getLogger().info(sender.getSender().getName() + " created a kit: " + result.getPasteUrl());
                        }
                    }
                });
                future.exceptionally(throwable -> {
                    PrimaryThread.run(ess, () -> sender.sendTl("createKitFailed", kitName));
                    ess.getLogger().log(Level.SEVERE, "Error creating kit: ", throwable);
                    return null;
                });
            } catch (Exception e) {
                PrimaryThread.run(ess, () -> sender.sendTl("createKitFailed", kitName));
                ess.getLogger().log(Level.SEVERE, "Error creating kit: ", e);
            }
        });
    }
}
