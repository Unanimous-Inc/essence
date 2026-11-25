package dev.essence.legacy.provider;

import dev.essence.providers.NullableProvider;

@NullableProvider
public interface TickCountProvider extends Provider {
    int getTickCount();
}
