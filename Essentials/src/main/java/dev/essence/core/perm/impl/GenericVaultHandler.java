package dev.essence.core.perm.impl;

import dev.essence.core.Essentials;

public class GenericVaultHandler extends AbstractVaultHandler {
    @Override
    public boolean tryProvider(Essentials ess) {
        return super.canLoad();
    }
}
