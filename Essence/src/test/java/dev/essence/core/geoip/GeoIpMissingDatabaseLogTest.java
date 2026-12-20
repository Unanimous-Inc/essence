/*
 * Essence - a bukkit plugin
 * Copyright (C) 2026 Essence contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package dev.essence.core.geoip;

import com.maxmind.geoip2.DatabaseReader;
import com.maxmind.geoip2.exception.GeoIp2Exception;
import com.maxmind.geoip2.model.CountryResponse;
import com.maxmind.geoip2.record.Country;
import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import dev.essence.api.v2.events.AsyncUserDataLoadEvent;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Pins how often a server without a GeoIP database says so.
 *
 * <p>{@code GeoIPListener#delayedJoin} answers a missing database with a warning per join
 * ({@code geoIpErrorOnJoin}, "Unable to fetch GeoIP data for {player}. Please ensure that your license key and
 * configuration are correct."). The actionable fact — this server has no database, fix the licence key or turn the
 * feature off — was already stated once by {@code reloadConfig} ({@code cantFindGeoIpDB}), and repeating a
 * configuration mistake for every player who joins turns the console into a wall of identical lines that names each
 * player instead of the setting. On a busy server the one line that matters is the one nobody can find.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class GeoIpMissingDatabaseLogTest {

    private ServerMock server;
    private Essence ess;
    private GeoIPListener listener;
    private DatabaseReader realReader;
    private final List<String> warnings = new ArrayList<>();
    private Handler collector;
    private Logger pluginLogger;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);

        final File userdata = new File(this.ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            userdata.mkdirs();
        }

        this.listener = this.ess.getGeoIP();
        this.realReader = this.reader();

        this.collector = new Handler() {
            @Override
            public void publish(final LogRecord record) {
                final String message = record.getMessage();
                if (record.getLevel() == Level.WARNING && message != null && message.contains("Unable to fetch GeoIP data")) {
                    GeoIpMissingDatabaseLogTest.this.warnings.add(message);
                }
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        };
        this.pluginLogger = Logger.getLogger(this.ess.getName());
        this.pluginLogger.addHandler(this.collector);
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        this.pluginLogger.removeHandler(this.collector);
        this.installReader(this.realReader);
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    /**
     * Starts every case from a listener that has not spoken yet: the flag is per listener, and the cases share one.
     */
    @BeforeEach
    public void forgetAnyEarlierAnnouncement() {
        this.warnings.clear();
        this.setAnnounced(true);
        this.setAnnounced(false);
        assertFalse(this.announced(),
                "GeoIPListener no longer keeps its announcement flag in an announcedMissingDatabase field");
    }

    @Test
    public void aServerWithoutADatabaseSaysSoOnceAndThenStaysQuiet() {
        Essence.TESTING = false;
        this.installReader(null);

        final PlayerMock first = this.joining("geoNoDbFirst");
        final PlayerMock second = this.joining("geoNoDbSecond");
        final PlayerMock third = this.joining("geoNoDbThird");

        for (final PlayerMock player : new PlayerMock[] {first, second, third}) {
            final User user = this.ess.getUser(player);
            this.listener.onDataLoad(new AsyncUserDataLoadEvent(user, null, false));
        }

        assertEquals(1, this.warnings.size(),
                "three joins on a server with no GeoIP database wrote " + this.warnings.size() + " warnings: "
                        + this.warnings + " - the missing database is one configuration state, and a line per join"
                        + " buries it under a copy for every player who joins");
        assertTrue(this.warnings.get(0).contains(first.getName()),
                "the first warning does not name the join it answered, so the operator cannot tell when the database"
                        + " stopped answering: " + this.warnings.get(0));
    }

    @Test
    public void aDatabaseThatRecoversAndFailsAgainSaysSoAgain() throws IOException, GeoIp2Exception {
        Essence.TESTING = false;
        this.installReader(this.workingReader());

        final PlayerMock whileWorking = this.joining("geoDbWorking");
        this.listener.onDataLoad(new AsyncUserDataLoadEvent(this.ess.getUser(whileWorking), null, false));

        this.installReader(null);
        final PlayerMock afterLoss = this.joining("geoDbLost");
        final PlayerMock later = this.joining("geoDbLater");
        for (final PlayerMock player : new PlayerMock[] {afterLoss, later}) {
            this.listener.onDataLoad(new AsyncUserDataLoadEvent(this.ess.getUser(player), null, false));
        }

        assertEquals(1, this.warnings.size(),
                "a database that answered, then stopped, wrote " + this.warnings.size() + " warnings: " + this.warnings
                        + " - the loss is a new event and the operator has to hear about it exactly once, so a"
                        + " server whose database disappears mid-day is not silenced by the earlier good state");
        assertTrue(this.warnings.get(0).contains(afterLoss.getName()),
                "the warning for a database that vanished mid-day does not name the join it answered: "
                        + this.warnings.get(0));
    }

    /** A reader that answers every address, so the listener sees a database it can use. */
    private DatabaseReader workingReader() throws IOException, GeoIp2Exception {
        final Country country = mock(Country.class);
        when(country.getName()).thenReturn("Testland");
        final CountryResponse response = mock(CountryResponse.class);
        when(response.getCountry()).thenReturn(country);
        final DatabaseReader reader = mock(DatabaseReader.class);
        when(reader.country(any(InetAddress.class))).thenReturn(response);
        return reader;
    }

    private PlayerMock joining(final String name) {
        final PlayerMock player = this.server.addPlayer(name);
        player.setAddress(new InetSocketAddress("203.0.113.9", 25565));
        return player;
    }

    private boolean announced() {
        try {
            final Field field = GeoIPListener.class.getDeclaredField("announcedMissingDatabase");
            field.setAccessible(true);
            return (Boolean) field.get(this.listener);
        } catch (final ReflectiveOperationException ex) {
            throw new AssertionError("GeoIPListener no longer keeps its announcement flag in an announcedMissingDatabase field", ex);
        }
    }

    private void setAnnounced(final boolean announced) {
        try {
            final Field field = GeoIPListener.class.getDeclaredField("announcedMissingDatabase");
            field.setAccessible(true);
            field.set(this.listener, announced);
        } catch (final ReflectiveOperationException ex) {
            throw new AssertionError("GeoIPListener no longer keeps its announcement flag in an announcedMissingDatabase field", ex);
        }
    }

    private DatabaseReader reader() {
        try {
            final Field field = GeoIPListener.class.getDeclaredField("mmreader");
            field.setAccessible(true);
            return (DatabaseReader) field.get(this.listener);
        } catch (final ReflectiveOperationException ex) {
            throw new AssertionError("GeoIPListener no longer keeps its database reader in an mmreader field", ex);
        }
    }

    private void installReader(final DatabaseReader reader) {
        try {
            final Field field = GeoIPListener.class.getDeclaredField("mmreader");
            field.setAccessible(true);
            field.set(this.listener, reader);
        } catch (final ReflectiveOperationException ex) {
            throw new AssertionError("GeoIPListener no longer keeps its database reader in an mmreader field", ex);
        }
    }
}
