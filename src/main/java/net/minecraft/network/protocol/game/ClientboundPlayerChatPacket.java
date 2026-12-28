package net.minecraft.network.protocol.game;

import net.minecraft.core.RegistryAccess;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.ChatType;
import net.minecraft.network.chat.PlayerChatMessage;
import net.minecraft.network.protocol.Packet;

import java.util.Optional;

public record ClientboundPlayerChatPacket(PlayerChatMessage message, ChatType.BoundNetwork chatType) implements Packet<ClientGamePacketListener> {
    public ClientboundPlayerChatPacket(FriendlyByteBuf pBuffer) {
        this(new PlayerChatMessage(pBuffer), new ChatType.BoundNetwork(pBuffer));
    }

    public void write(FriendlyByteBuf pBuffer) {
        this.message.write(pBuffer);
        this.chatType.write(pBuffer);
    }

    public void handle(ClientGamePacketListener pHandler) {
        pHandler.handlePlayerChat(this);
    }

    public boolean isSkippable() {
        return true;
    }

    public Optional<ChatType.Bound> resolveChatType(RegistryAccess pRegistryAccess) {
        return this.chatType.resolve(pRegistryAccess);
    }
}
