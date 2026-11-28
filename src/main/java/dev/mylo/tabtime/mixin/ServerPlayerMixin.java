package dev.mylo.tabtime.mixin;

import dev.mylo.tabtime.TabTime;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Puts each online player's playtime next to their name wherever vanilla sends their tab list name. */
@Mixin(ServerPlayer.class)
abstract class ServerPlayerMixin {
	@Inject(method = "getTabListDisplayName", at = @At("HEAD"), cancellable = true)
	private void tabtime$withPlayTime(CallbackInfoReturnable<Component> cir) {
		cir.setReturnValue(TabTime.onlineRow((ServerPlayer) (Object) this));
	}
}
