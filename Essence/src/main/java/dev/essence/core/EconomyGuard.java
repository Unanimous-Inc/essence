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
package dev.essence.core;

import dev.essence.legacy.api.IEssence;
import dev.essence.legacy.api.TranslatableException;

/**
 * The one door every money entry point asks before it changes a balance.
 *
 * <p>{@code disable-eco} used to be honoured only by the readers that knew to ask it. Every command that moved money
 * ran, wrote nothing and answered as though it had: {@code User#setMoneyRefusal} returns {@code null} - the success
 * answer - for a write it never made, so {@code /eco set Zed 100} answered the {@code $0} the disabled read returns
 * and {@code /eco give} reported no error at all. A buy or sell sign took its price in the customer's mind and the
 * ledger never moved.</p>
 *
 * <p>Every money door asks here as it resolves the account it is about to change, so a money command added later has
 * one place to look rather than a check to remember copying.</p>
 */
public final class EconomyGuard {

    /** The key of the refusal every money entry point answers with. */
    public static final String DISABLED_KEY = "ecoMoneyDisabled";

    private EconomyGuard() {
    }

    /**
     * Whether this server's economy may move a balance.
     *
     * @param ess the running plugin, whose settings carry {@code disable-eco}
     * @return true unless the operator switched the economy off
     */
    public static boolean isEnabled(final IEssence ess) {
        return !ess.getSettings().isEcoDisabled();
    }

    /**
     * Refuses a money door that was asked to change a balance on a server whose economy is off.
     *
     * @param ess the running plugin, whose settings carry {@code disable-eco}
     * @throws TranslatableException the one refusal sentence every money entry point answers with
     */
    public static void requireEnabled(final IEssence ess) throws TranslatableException {
        if (!isEnabled(ess)) {
            throw new TranslatableException(DISABLED_KEY);
        }
    }
}
