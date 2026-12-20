package dev.essence.core.xmpp;

import dev.essence.core.IConf;
import dev.essence.core.config.ConfigurateUtil;
import dev.essence.core.config.EssenceConfiguration;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public class UserManager implements IConf {
    private static final String ADDRESS = "address";
    private static final String SPY = "spy";
    private final transient EssenceConfiguration users;
    private final transient List<String> spyusers = Collections.synchronizedList(new ArrayList<>());

    UserManager(final File folder) {
        users = new EssenceConfiguration(new File(folder, "users.yml"));
        reloadConfig();
    }

    final boolean isSpy(final String username) {
        return users.getBoolean(username.toLowerCase(Locale.ENGLISH) + "." + SPY, false);
    }

    boolean writeSpy(final String username, final boolean spy) {
        return setUser("The XMPP spy flag of " + username, username.toLowerCase(Locale.ENGLISH), getAddress(username),
                spy);
    }

    void setSpy(final String username, final boolean spy) {
        writeSpy(username, spy);
    }

    final String getAddress(final String username) {
        return users.getString(username.toLowerCase(Locale.ENGLISH) + "." + ADDRESS, null);
    }

    final String getUserByAddress(final String search) {
        final Set<String> usernames = ConfigurateUtil.getRootNodeKeys(users);
        for (final String username : usernames) {
            final String address = users.getString(username + "." + ADDRESS, null);
            if (search.equalsIgnoreCase(address)) {
                return username;
            }
        }
        return null;
    }

    boolean linkAddress(final String username, final String address) {
        return setUser("The XMPP address of " + username, username.toLowerCase(Locale.ENGLISH), address,
                isSpy(username));
    }

    void setAddress(final String username, final String address) {
        linkAddress(username, address);
    }

    List<String> getSpyUsers() {
        return spyusers;
    }

    private boolean setUser(final String subject, final String username, final String address, final boolean spy) {
        final Map<String, Object> userdata = new HashMap<>();
        userdata.put(ADDRESS, address);
        userdata.put(SPY, spy);
        users.setRaw(username, userdata);
        // writeNow, not save(): save() hands the bytes to a queue that only logs a refusal, and the reload below would
        // then put this file's previous contents back in memory - so a caller that announced the address would be
        // announcing something no restart would find.
        final boolean written = users.writeNow(subject);
        // Either way the file is the truth: on a refusal this drops the value just set above rather than serving it.
        reloadConfig();
        return written;
    }

    @Override
    public final void reloadConfig() {
        users.load();
        spyusers.clear();
        final Set<String> keys = ConfigurateUtil.getRootNodeKeys(users);
        for (final String key : keys) {
            if (isSpy(key)) {
                final String address = getAddress(key);
                if (address != null) {
                    spyusers.add(address);
                }
            }
        }
    }
}
