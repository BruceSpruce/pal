package io.github.brucespruce.pal;

import com.mojang.authlib.GameProfile;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import org.bukkit.Location;
import org.bukkit.craftbukkit.CraftWorld;

/** The body: a real server player whose physics run on the server instead of a client. */
final class BotPlayer extends ServerPlayer {
    private BotPlayer(MinecraftServer server, ServerLevel level, GameProfile profile) {
        super(server, level, profile, ClientInformation.createDefault());
    }

    static BotPlayer create(String name, Location at) {
        ServerLevel level = ((CraftWorld) at.getWorld()).getHandle();
        MinecraftServer server = level.getServer();
        UUID id = UUID.nameUUIDFromBytes(("Pal:" + name).getBytes(StandardCharsets.UTF_8));
        GameProfile profile = new GameProfile(id, name);
        BotPlayer bot = new BotPlayer(server, level, profile);
        bot.snapTo(at.getX(), at.getY(), at.getZ(), at.getYaw(), 0f);
        server.getPlayerList().placeNewPlayer(new BotConnection(), bot, CommonListenerCookie.createInitial(profile, false));
        return bot;
    }

    void leave() {
        level().getServer().getPlayerList().remove(this);
    }

    boolean disconnected() {
        return ((BotConnection) connection.connection).closed();
    }

    /** Forward (0..1) along the current yaw; jump also swims up. */
    void steer(float forward, boolean jump, boolean sprint) {
        this.zza = forward;
        this.xxa = 0f;
        setJumping(jump);
        setSprinting(sprint && forward > 0f);
        setShiftKeyDown(false);
    }

    void face(float yaw, float pitch) {
        setYRot(yaw);
        setYHeadRot(yaw);
        setXRot(pitch);
    }

    @Override
    public void tick() {
        // normally driven by client packets
        connection.tickClientLoadTimeout();
        if (tickCount % 10 == 0) {
            connection.resetPosition();
            level().getChunkSource().move(this);
        }
        super.tick();
        doTick();
    }

    /** false: the server computes movement and fall damage. */
    @Override public boolean isClientAuthoritative() { return false; }
}
