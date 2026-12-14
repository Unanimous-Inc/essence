package dev.essence.legacy.provider.providers;

import io.papermc.paper.text.PaperComponents;
import net.kyori.adventure.identity.Identified;
import net.kyori.adventure.identity.Identity;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.ComponentLike;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;
import org.jetbrains.annotations.NotNull;

import java.util.function.Consumer;

public class PaperCommandSender extends BukkitSenderProvider {
    private static final boolean FORWARDING_SENDER_AVAILABLE;

    static {
        boolean jmpHappy;
        try {
            Bukkit.createCommandSender(component -> {});
            jmpHappy = true;
        } catch (NoSuchMethodError ignored) {
            jmpHappy = false;
        }
        FORWARDING_SENDER_AVAILABLE = jmpHappy;
    }

    public PaperCommandSender(ConsoleCommandSender base, MessageHook hook) {
        super(base, hook);
    }

    public static boolean forwardingSenderAvailable() {
        return FORWARDING_SENDER_AVAILABLE;
    }

    public static CommandSender createCommandSender(Consumer<String> consumer) {
        if (!forwardingSenderAvailable()) {
            return null;
        }
        return Bukkit.createCommandSender(component -> consumer.accept(PaperComponents.legacySectionSerializer().serialize(component)));
    }

    @Override
    public void sendMessage(ComponentLike message) {
        sendDumbComponent(message.asComponent());
    }

    // Adventure 5 dropped the identity overloads from Audience, so these no longer override
    // anything; they stay as plain methods that still route through the same string sender.
    public void sendMessage(@NotNull Identified source, ComponentLike message) {
        sendDumbComponent(message.asComponent());
    }

    public void sendMessage(@NotNull Identity source, ComponentLike message) {
        sendDumbComponent(message.asComponent());
    }

    @Override
    public void sendMessage(@NotNull Component message) {
        sendDumbComponent(message);
    }

    public void sendMessage(@NotNull Identified source, @NotNull Component message) {
        sendDumbComponent(message);
    }

    public void sendMessage(@NotNull Identity source, @NotNull Component message) {
        sendDumbComponent(message);
    }

    public void sendDumbComponent(Component message) {
        sendMessage(PaperComponents.legacySectionSerializer().serialize(message));
    }

    @Override
    public @NotNull Component name() {
        return base.name();
    }
}
