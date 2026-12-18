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
package dev.essence.core.monitoring;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the reasons a configured DSN is refused before the SDK sees it, and that a real-looking one is not refused by
 * mistake.
 *
 * <p>No server and no client: this is the whole of the check the operator's one warning line reports.</p>
 */
public class DsnCheckTest {

    @Test
    public void aDsnWithAKeyAHostAndAProjectIsAccepted() {
        assertNull(DsnCheck.problemWith(
                        "https://ef75b0fd7cb849ae3c168479c22bf75a@o4512596616609792.ingest.de.sentry.io/4512623998140496"),
                "the shipped project DSN was refused");
        assertNull(DsnCheck.problemWith("http://key@localhost:9000/12"),
                "a self-hosted DSN with a port was refused");
    }

    @Test
    public void textThatIsNotAUrlIsRefused() {
        assertEquals("it is not a URL", DsnCheck.problemWith("not a dsn"), "free text was not refused as a URL");
        assertEquals("its scheme is not http or https", DsnCheck.problemWith("ftp://key@host/1"),
                "a DSN on another scheme was accepted");
        assertEquals("it carries no key", DsnCheck.problemWith("https://host/1"),
                "a DSN without a public key was accepted");
        assertEquals("it ends without a project id", DsnCheck.problemWith("https://key@host/"),
                "a DSN without a project id was accepted");
    }

    @Test
    public void theReasonNeverQuotesTheDsn() {
        final String secret = "https://0123456789abcdef@host/";
        final String reason = DsnCheck.problemWith(secret);
        assertTrue(reason != null && !reason.contains("0123456789abcdef"),
                "the refusal quotes the DSN, and with it the project key: " + reason);
    }
}
