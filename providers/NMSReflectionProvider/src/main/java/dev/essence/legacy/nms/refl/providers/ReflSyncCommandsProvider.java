package dev.essence.legacy.nms.refl.providers;

import dev.essence.legacy.nms.refl.ReflUtil;
import dev.essence.legacy.provider.SyncCommandsProvider;
import dev.essence.providers.ProviderData;
import org.bukkit.Bukkit;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

@ProviderData(description = "Reflection Sync Commands Provider")
public class ReflSyncCommandsProvider implements SyncCommandsProvider {
    private final MethodHandle nmsSyncCommands;

    public ReflSyncCommandsProvider() {
        MethodHandle syncCommands = null;
        final Class<?> nmsClass = ReflUtil.getOBCClass("CraftServer");
        try {
            syncCommands = MethodHandles.lookup().findVirtual(nmsClass, "syncCommands", MethodType.methodType(void.class));
        } catch (final Exception ignored) {
            // This will fail below 1.13, this is okay, we will fail silently!
        }
        nmsSyncCommands = syncCommands;
    }

    @Override
    public void syncCommands() {
        if (nmsSyncCommands != null) {
            try {
                nmsSyncCommands.invoke(Bukkit.getServer());
            } catch (Throwable throwable) {
                throwable.printStackTrace();
            }
        }
    }
}
