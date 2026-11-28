package dev.mylo.tabtime.mixin;

import java.util.List;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Lets the mod fill a player info packet with rows that have no {@code ServerPlayer} behind them,
 * which is how offline players get into the tab list.
 */
@Mixin(ClientboundPlayerInfoUpdatePacket.class)
public interface PlayerInfoUpdatePacketAccessor {
	@Mutable
	@Accessor("entries")
	void tabtime$setEntries(List<ClientboundPlayerInfoUpdatePacket.Entry> entries);
}
