package dev.essence.core.perm.impl;

import dev.essence.core.Essence;

public class GenericVaultHandler extends AbstractVaultHandler {
    @Override
    public boolean tryProvider(Essence ess) {
        return super.canLoad();
    }
}
