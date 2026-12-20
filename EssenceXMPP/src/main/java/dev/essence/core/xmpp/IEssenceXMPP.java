package dev.essence.core.xmpp;

import dev.essence.core.IEssence;
import dev.essence.legacy.api.IUser;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.util.List;

public interface IEssenceXMPP extends Plugin {
    String getAddress(final Player user);

    String getAddress(final String name);

    List<String> getSpyUsers();

    IUser getUserByAddress(final String address);

    boolean sendMessage(final Player user, final String message);

    boolean sendMessage(final String address, final String message);

    void setAddress(final Player user, final String address);

    /**
     * Links an address and answers whether the file holds it.
     *
     * @param user the player the address belongs to
     * @param address the bare XMPP address
     * @return true when the store holds the address after the call
     */
    boolean linkAddress(final Player user, final String address);

    boolean toggleSpy(final Player user);

    /**
     * Toggles spy for a player and answers the state the file holds afterwards.
     *
     * @param user the player the toggle applies to
     * @return the flag now stored, or null when the file refused the write
     */
    Boolean toggleSpyAndConfirm(final Player user);

    void broadcastMessage(final IUser sender, final String message, final String xmppAddress);

    IEssence getEss();
}
