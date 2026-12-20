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
import com.maxmind.geoip2.exception.AddressNotFoundException;
import com.maxmind.geoip2.model.CountryResponse;
import com.maxmind.geoip2.record.Country;
import dev.essence.api.v2.events.AsyncUserDataLoadEvent;
import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import dev.essence.core.I18n;
import dev.essence.core.User;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.lang.reflect.Field;
import java.net.InetAddress;
import java.net.InetSocketAddress;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Pins what a GeoIP answer that is not an answer looks like to the players who read it.
 *
 * <p>A lookup can fail to establish a country in two ways: the database has no record of the address, or it has a
 * record whose country name is absent. Neither is a country, and the plugin already owns the sentence for that case
 * - {@code geoipCantFind}, "comes from an unknown country" - which today is sent only for a local address. These
 * cases assert that the sentence is what a staff member reads in both shapes, and that no location is written for
 * the player to be shown by {@code /whois} afterwards.</p>
 *
 * <p>The database reader is a private field with no seam, so each case puts a mock {@link DatabaseReader} in it and
 * fires the same event the join flow fires. That is the only stand-in in the case: the listener, the config, the
 * permissions and the messages are the shipped ones.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class GeoIpUnknownAnswerTest {

    private ServerMock server;
    private Essence ess;
    private GeoIPListener listener;
    private DatabaseReader realReader;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);

        // A user lookup writes userdata asynchronously; without the folder, that task fails the plugin.
        final File userdata = new File(this.ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            userdata.mkdirs();
        }

        this.listener = this.ess.getGeoIP();
        this.realReader = this.reader();
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @AfterEach
    public void restoreReader() {
        Essence.TESTING = true;
        this.installReader(this.realReader);
    }

    @Test
    public void anAddressTheDatabaseHasNoRecordOfIsAnnouncedAsUnknown() throws Exception {
        Essence.TESTING = false;
        final PlayerMock staff = this.staff("geoNoRecordStaff");
        final PlayerMock joining = this.joining("geoNoRecordJoiner");

        final DatabaseReader reader = mock(DatabaseReader.class);
        when(reader.country(any(InetAddress.class))).thenThrow(new AddressNotFoundException("no record of this address"));
        this.installReader(reader);

        this.listener.onDataLoad(new AsyncUserDataLoadEvent(this.ess.getUser(joining), null, false));

        assertTrue(this.messages(staff).contains(this.expected("geoipCantFind", joining.getDisplayName())),
                "a staff member watching joins was not told the country is unknown: if GeoIPListener#delayedJoin let"
                        + " an AddressNotFoundException for a public address fall through to the join announcement, the"
                        + " staff reads that the player \"comes from \" with nothing after it - a blank presented as a"
                        + " country - instead of the unknown-country sentence the same failure already sends for a"
                        + " local address");
        assertNull(this.ess.getUser(joining).getGeoLocation(),
                "a lookup that could not answer still wrote a location for the player: if the failed lookup fell"
                        + " through to User#setGeoLocation with an empty builder, /whois prints a Location line with"
                        + " nothing in it and every reader takes the emptiness for an answer");
    }

    @Test
    public void aRecordWithoutACountryNameIsAnnouncedAsUnknown() throws Exception {
        Essence.TESTING = false;
        final PlayerMock staff = this.staff("geoNoCountryStaff");
        final PlayerMock joining = this.joining("geoNoCountryJoiner");

        final Country country = mock(Country.class);
        when(country.getName()).thenReturn(null);
        final CountryResponse response = mock(CountryResponse.class);
        when(response.getCountry()).thenReturn(country);
        final DatabaseReader reader = mock(DatabaseReader.class);
        when(reader.country(any(InetAddress.class))).thenReturn(response);
        this.installReader(reader);

        this.listener.onDataLoad(new AsyncUserDataLoadEvent(this.ess.getUser(joining), null, false));

        assertTrue(this.messages(staff).contains(this.expected("geoipCantFind", joining.getDisplayName())),
                "a staff member watching joins was not told the country is unknown: if the country name is appended"
                        + " to the answer without a null check, the announcement says the player comes from null and"
                        + " the staff reads a database artefact as a place");
        final User user = this.ess.getUser(joining);
        assertNull(user.getGeoLocation(),
                "a record whose country name is absent wrote a location for the player: if the assembled answer is"
                        + " stored before it is checked, /whois shows Location: null for a player whose country the"
                        + " database does not name");
    }

    /** A player holding the node the geo announcements are sent to. */
    private PlayerMock staff(final String name) {
        final PlayerMock player = this.server.addPlayer(name);
        player.addAttachment(this.ess, "essence.geoip.show", true);
        return player;
    }

    /** A player joining from a public address the database is asked about. */
    private PlayerMock joining(final String name) {
        final PlayerMock player = this.server.addPlayer(name);
        player.setAddress(new InetSocketAddress("203.0.113.9", 25565));
        return player;
    }

    private DatabaseReader reader() {
        try {
            final Field field = GeoIPListener.class.getDeclaredField("mmreader");
            field.setAccessible(true);
            return (DatabaseReader) field.get(this.listener);
        } catch (final ReflectiveOperationException ex) {
            throw new AssertionError("GeoIPListener no longer keeps its database reader in an mmreader field, so a lookup cannot be stubbed for this case", ex);
        }
    }

    private void installReader(final DatabaseReader reader) {
        try {
            final Field field = GeoIPListener.class.getDeclaredField("mmreader");
            field.setAccessible(true);
            field.set(this.listener, reader);
        } catch (final ReflectiveOperationException ex) {
            throw new AssertionError("GeoIPListener no longer keeps its database reader in an mmreader field, so a lookup cannot be stubbed for this case", ex);
        }
    }

    /** The wording a player reads for a translation key and its arguments. */
    private String expected(final String key, final String... args) {
        return this.ess.getAdventureFacet().miniToLegacy(I18n.tlLiteral(key, (Object[]) args));
    }

    private String messages(final PlayerMock player) {
        final StringBuilder builder = new StringBuilder();
        String message = player.nextMessage();
        while (message != null) {
            builder.append(message).append('\n');
            message = player.nextMessage();
        }
        return builder.toString();
    }
}
