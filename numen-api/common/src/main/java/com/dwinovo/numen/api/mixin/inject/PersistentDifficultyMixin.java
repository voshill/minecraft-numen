package com.dwinovo.numen.api.mixin.inject;

import net.minecraft.server.MinecraftServer;
import net.minecraft.world.Difficulty;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MinecraftServer.class)
public abstract class PersistentDifficultyMixin {
    @Inject(method = "setDifficulty", at = @At("RETURN"))
    private void numen$saveDifficulty(Difficulty requested, boolean force, CallbackInfo ci) {
        var server = (MinecraftServer) (Object) this;
        if (!server.isDedicatedServer()) return;
        try {
            com.dwinovo.numen.api.config.PersistentDifficulty.save(server.getServerDirectory().resolve("server.properties"),
                    server.getWorldData().getDifficulty().getSerializedName());
        } catch (java.io.IOException e) {
            com.dwinovo.numen.api.Constants.LOG.error("[numen] failed to persist live difficulty", e);
        }
    }
}
