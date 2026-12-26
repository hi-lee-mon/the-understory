package com.understory.verify;

import com.mojang.authlib.GameProfile;
import com.understory.network.InvitationVisibilityPayload;
import com.understory.network.OpenBookPayload;
import com.understory.network.OpenInvitationPayload;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** 検証用プレイヤー生成。通常 ServerPlayer の次元転移に必要な接続を内向きチャンネルで用意する。 */
final class VerificationPlayers {
    private VerificationPlayers() {
    }

    static ServerPlayer realPlayer(ServerLevel level, String name) {
        return realPlayer(level, UUID.randomUUID(), name);
    }

    static ServerPlayer realPlayer(ServerLevel level, UUID uuid, String name) {
        ServerPlayer player = new ServerPlayer(
                level.getServer(),
                level,
                new GameProfile(uuid, name),
                ClientInformation.createDefault());
        CapturingPackets.install(level.getServer(), player);
        return player;
    }

    static final class CapturingPackets extends ServerGamePacketListenerImpl {
        private final List<Packet<?>> packets = new ArrayList<>();

        private CapturingPackets(MinecraftServer server, ServerPlayer player) {
            super(server, memoryConnection(), player,
                    CommonListenerCookie.createInitial(player.getGameProfile(), false));
        }

        static Connection memoryConnection() {
            try {
                Connection connection = new Connection(PacketFlow.SERVERBOUND);
                java.lang.reflect.Field channel = Connection.class.getDeclaredField("channel");
                channel.setAccessible(true);
                channel.set(connection, new EmbeddedChannel());
                return connection;
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("検証用の内向き接続を作れませんでした", e);
            }
        }

        static CapturingPackets install(MinecraftServer server, ServerPlayer player) {
            return new CapturingPackets(server, player);
        }

        @Override
        public void send(Packet<?> packet) {
            packets.add(packet);
        }

        @Override
        public void send(Packet<?> packet, @javax.annotation.Nullable PacketSendListener sendListener) {
            packets.add(packet);
        }

        InvitationVisibilityPayload lastInvitationVisibility() {
            for (int i = packets.size() - 1; i >= 0; i--) {
                if (packets.get(i) instanceof ClientboundCustomPayloadPacket packet
                        && packet.payload() instanceof InvitationVisibilityPayload visibility) {
                    return visibility;
                }
            }
            return null;
        }

        OpenBookPayload lastOpenBook() {
            for (int i = packets.size() - 1; i >= 0; i--) {
                if (packets.get(i) instanceof ClientboundCustomPayloadPacket packet
                        && packet.payload() instanceof OpenBookPayload open) {
                    return open;
                }
            }
            return null;
        }

        OpenInvitationPayload lastOpenInvitation() {
            for (int i = packets.size() - 1; i >= 0; i--) {
                if (packets.get(i) instanceof ClientboundCustomPayloadPacket packet
                        && packet.payload() instanceof OpenInvitationPayload open) {
                    return open;
                }
            }
            return null;
        }

        com.understory.network.FogCellSyncPayload lastFogCellSync() {
            for (int i = packets.size() - 1; i >= 0; i--) {
                if (packets.get(i) instanceof ClientboundCustomPayloadPacket packet
                        && packet.payload() instanceof com.understory.network.FogCellSyncPayload sync) {
                    return sync;
                }
            }
            return null;
        }

        com.understory.network.MoonlightCycleSyncPayload lastMoonlightCycleSync() {
            for (int i = packets.size() - 1; i >= 0; i--) {
                if (packets.get(i) instanceof ClientboundCustomPayloadPacket packet
                        && packet.payload() instanceof com.understory.network.MoonlightCycleSyncPayload sync) {
                    return sync;
                }
            }
            return null;
        }

        com.understory.network.OpenEndingScreenPayload lastOpenEndingScreen() {
            for (int i = packets.size() - 1; i >= 0; i--) {
                if (packets.get(i) instanceof ClientboundCustomPayloadPacket packet
                        && packet.payload() instanceof com.understory.network.OpenEndingScreenPayload open) {
                    return open;
                }
            }
            return null;
        }

        com.understory.network.MusicCatalogSyncPayload lastMusicCatalogSync() {
            for (int i = packets.size() - 1; i >= 0; i--) {
                if (packets.get(i) instanceof ClientboundCustomPayloadPacket packet
                        && packet.payload() instanceof com.understory.network.MusicCatalogSyncPayload catalog) {
                    return catalog;
                }
            }
            return null;
        }

        com.understory.network.MusicDirectionSyncPayload lastMusicDirection() {
            for (int i = packets.size() - 1; i >= 0; i--) {
                if (packets.get(i) instanceof ClientboundCustomPayloadPacket packet
                        && packet.payload() instanceof com.understory.network.MusicDirectionSyncPayload direction) {
                    return direction;
                }
            }
            return null;
        }

        /** MUS-01検証用——directionの送信系列を古い順で返す。serial単調性・冪等heartbeatの検査に使う。 */
        java.util.List<com.understory.network.MusicDirectionSyncPayload> musicDirections() {
            java.util.List<com.understory.network.MusicDirectionSyncPayload> directions = new java.util.ArrayList<>();
            for (Packet<?> raw : packets) {
                if (raw instanceof ClientboundCustomPayloadPacket packet
                        && packet.payload() instanceof com.understory.network.MusicDirectionSyncPayload direction) {
                    directions.add(direction);
                }
            }
            return directions;
        }

        /** MUS-05検証用——reading contextの送信系列を古い順で返す。 */
        java.util.List<com.understory.network.ReadingMusicContextPayload> readingContexts() {
            java.util.List<com.understory.network.ReadingMusicContextPayload> contexts = new java.util.ArrayList<>();
            for (Packet<?> raw : packets) {
                if (raw instanceof ClientboundCustomPayloadPacket packet
                        && packet.payload() instanceof com.understory.network.ReadingMusicContextPayload context) {
                    contexts.add(context);
                }
            }
            return contexts;
        }

        void clearPackets() {
            packets.clear();
        }

        com.understory.network.EndingBlackoutPayload lastEndingBlackout() {
            for (int i = packets.size() - 1; i >= 0; i--) {
                if (packets.get(i) instanceof ClientboundCustomPayloadPacket packet
                        && packet.payload() instanceof com.understory.network.EndingBlackoutPayload blackout) {
                    return blackout;
                }
            }
            return null;
        }

        com.understory.network.EndingVisualPayload lastEndingVisual() {
            for (int i = packets.size() - 1; i >= 0; i--) {
                if (packets.get(i) instanceof ClientboundCustomPayloadPacket packet
                        && packet.payload() instanceof com.understory.network.EndingVisualPayload visual) {
                    return visual;
                }
            }
            return null;
        }


        com.understory.network.MeasurementControlPayload lastMeasurementControl() {
            for (int i = packets.size() - 1; i >= 0; i--) {
                if (packets.get(i) instanceof ClientboundCustomPayloadPacket packet
                        && packet.payload() instanceof com.understory.network.MeasurementControlPayload control) {
                    return control;
                }
            }
            return null;
        }

        com.understory.network.TransferFxPayload lastTransferFx() {
            for (int i = packets.size() - 1; i >= 0; i--) {
                if (packets.get(i) instanceof ClientboundCustomPayloadPacket packet
                        && packet.payload() instanceof com.understory.network.TransferFxPayload transferFx) {
                    return transferFx;
                }
            }
            return null;
        }

        String lastSystemChatContent() {
            for (int i = packets.size() - 1; i >= 0; i--) {
                if (packets.get(i) instanceof net.minecraft.network.protocol.game.ClientboundSystemChatPacket chat && !chat.overlay()) {
                    return chat.content().getString();
                }
            }
            return null;
        }

        java.util.List<net.minecraft.network.protocol.game.ClientboundSystemChatPacket> overlaySystemChats() {
            java.util.List<net.minecraft.network.protocol.game.ClientboundSystemChatPacket> result = new ArrayList<>();
            for (Packet<?> packet : packets) {
                if (packet instanceof net.minecraft.network.protocol.game.ClientboundSystemChatPacket chat && chat.overlay()) {
                    result.add(chat);
                }
            }
            return result;
        }

        int systemChatCount(String content) {
            int count = 0;
            for (Packet<?> packet : packets) {
                if (packet instanceof net.minecraft.network.protocol.game.ClientboundSystemChatPacket chat
                        && !chat.overlay() && chat.content().getString().equals(content)) {
                    count++;
                }
            }
            return count;
        }

        net.minecraft.sounds.SoundEvent lastSoundEvent() {
            for (int i = packets.size() - 1; i >= 0; i--) {
                if (packets.get(i) instanceof ClientboundSoundPacket packet) {
                    return packet.getSound().value();
                }
                if (packets.get(i) instanceof net.minecraft.network.protocol.game.ClientboundSoundEntityPacket packet) {
                    return packet.getSound().value();
                }
            }
            return null;
        }

        ClientboundSoundPacket lastSoundPacket() {
            for (int i = packets.size() - 1; i >= 0; i--) {
                if (packets.get(i) instanceof ClientboundSoundPacket packet) {
                    return packet;
                }
            }
            return null;
        }

        int soundPacketCount() {
            int count = 0;
            for (Packet<?> packet : packets) {
                if (packet instanceof ClientboundSoundPacket) {
                    count++;
                }
            }
            return count;
        }

        int soundPacketCount(net.minecraft.resources.ResourceLocation soundId) {
            int count = 0;
            for (Packet<?> packet : packets) {
                if (soundMatches(packet, soundId)) {
                    count++;
                }
            }
            return count;
        }

        float lastSoundVolume(net.minecraft.resources.ResourceLocation soundId) {
            for (int i = packets.size() - 1; i >= 0; i--) {
                Packet<?> packet = packets.get(i);
                if (!soundMatches(packet, soundId)) {
                    continue;
                }
                if (packet instanceof ClientboundSoundPacket sound) {
                    return sound.getVolume();
                }
                return ((net.minecraft.network.protocol.game.ClientboundSoundEntityPacket) packet).getVolume();
            }
            return Float.NaN;
        }

        float lastSoundPitch(net.minecraft.resources.ResourceLocation soundId) {
            for (int i = packets.size() - 1; i >= 0; i--) {
                Packet<?> packet = packets.get(i);
                if (!soundMatches(packet, soundId)) {
                    continue;
                }
                if (packet instanceof ClientboundSoundPacket sound) {
                    return sound.getPitch();
                }
                return ((net.minecraft.network.protocol.game.ClientboundSoundEntityPacket) packet).getPitch();
            }
            return Float.NaN;
        }

        private static boolean soundMatches(Packet<?> packet, net.minecraft.resources.ResourceLocation soundId) {
            net.minecraft.sounds.SoundEvent event = null;
            if (packet instanceof ClientboundSoundPacket sound) {
                event = sound.getSound().value();
            } else if (packet instanceof net.minecraft.network.protocol.game.ClientboundSoundEntityPacket sound) {
                event = sound.getSound().value();
            }
            return event != null && soundId.equals(net.minecraft.core.registries.BuiltInRegistries.SOUND_EVENT.getKey(event));
        }

        net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket lastParticlePacket() {
            for (int i = packets.size() - 1; i >= 0; i--) {
                if (packets.get(i) instanceof net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket packet) {
                    return packet;
                }
            }
            return null;
        }

        int particlePacketCount() {
            int count = 0;
            for (Packet<?> packet : packets) {
                if (packet instanceof net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket) {
                    count++;
                }
            }
            return count;
        }

        List<net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket> blockUpdates() {
            List<net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket> result = new ArrayList<>();
            for (Packet<?> packet : packets) {
                if (packet instanceof net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket update) {
                    result.add(update);
                }
            }
            return result;
        }

        com.understory.network.EdgeCompassTargetPayload lastEdgeCompassTarget() {
            for (int i = packets.size() - 1; i >= 0; i--) {
                if (packets.get(i) instanceof ClientboundCustomPayloadPacket packet
                        && packet.payload() instanceof com.understory.network.EdgeCompassTargetPayload target) {
                    return target;
                }
            }
            return null;
        }
    }
}
