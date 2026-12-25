package com.example.raiders;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;

public class RaidersMod implements ModInitializer {
    private final Team team = new Team();

    @Override
    public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(team::load);
        ServerTickEvents.END_SERVER_TICK.register(team::tick);
        ServerLifecycleEvents.SERVER_STOPPING.register(team::stop);
    }
}
