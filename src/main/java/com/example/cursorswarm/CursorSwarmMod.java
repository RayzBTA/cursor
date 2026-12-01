package com.example.cursorswarm;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.SpawnGroup;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;

import java.util.*;

import static net.minecraft.server.command.CommandManager.argument;
import static net.minecraft.server.command.CommandManager.literal;

public class CursorSwarmMod implements ModInitializer {
    public static final String ID = "cursorswarm";

    public static final EntityType<CursorEntity> CURSOR = Registry.register(Registries.ENTITY_TYPE, Identifier.of(ID, "cursor"),
        EntityType.Builder.<CursorEntity>create(CursorEntity::new, SpawnGroup.MISC)
            .dimensions(0.25f, 0.25f).maxTrackingRange(12).trackingTickInterval(1).build("cursor"));

    public static final EntityType<CraftHologramEntity> HOLO = Registry.register(Registries.ENTITY_TYPE, Identifier.of(ID, "craft_hologram"),
        EntityType.Builder.<CraftHologramEntity>create(CraftHologramEntity::new, SpawnGroup.MISC)
            .dimensions(1f, 1f).maxTrackingRange(12).trackingTickInterval(1).build("craft_hologram"));

    public static final Map<UUID, Swarm> SWARMS = new HashMap<>();

    @Override public void onInitialize() {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            for (Swarm s : new ArrayList<>(SWARMS.values())) s.tick();
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            for (Swarm s : new ArrayList<>(SWARMS.values())) s.stop();
            SWARMS.clear();
        });
        CommandRegistrationCallback.EVENT.register((d, reg, env) -> d.register(literal("cursors")
            .then(literal("start").executes(c -> start(c.getSource(), 60))
                .then(argument("count", IntegerArgumentType.integer(1, 200))
                    .executes(c -> start(c.getSource(), IntegerArgumentType.getInteger(c, "count")))))
            .then(literal("stop").executes(c -> {
                ServerPlayerEntity p = c.getSource().getPlayerOrThrow();
                Swarm s = SWARMS.get(p.getUuid());
                if (s != null) s.stop();
                return 1;
            }))));
    }

    private static int start(ServerCommandSource src, int count) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayerEntity p = src.getPlayerOrThrow();
        Swarm old = SWARMS.get(p.getUuid());
        if (old != null) old.stop();
        Swarm s = new Swarm(p, count);
        SWARMS.put(p.getUuid(), s);
        src.sendFeedback(() -> Text.literal("Enxame de " + count + " cursores iniciado. /cursors stop para parar."), false);
        return 1;
    }
}
