package net.minecraft.network.chat;

import net.minecraft.Util;
import net.minecraft.world.entity.player.ProfilePublicKey;

import java.util.UUID;

import javax.annotation.Nullable;

public record ChatSender(UUID profileId, @Nullable ProfilePublicKey profilePublicKey) {
    public static final ChatSender SYSTEM = new ChatSender(Util.NIL_UUID, (ProfilePublicKey) null);

    public boolean isSystem() {
        return SYSTEM.equals(this);
    }
}
