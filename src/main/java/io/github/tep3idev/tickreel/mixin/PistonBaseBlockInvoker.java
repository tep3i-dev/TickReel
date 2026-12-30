package io.github.tep3idev.tickreel.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.SignalGetter;
import net.minecraft.world.level.block.piston.PistonBaseBlock;

/**
 * ピストンの「いま動力を受けているか」の判定（private）。BUD 状態の判定で vanilla と同じ式（真上の準接続を含む）を使うため、
 * 複製せずにそのまま呼ぶ。
 */
@Mixin(PistonBaseBlock.class)
public interface PistonBaseBlockInvoker {
	@Invoker("getNeighborSignal")
	boolean tickreel$getNeighborSignal(SignalGetter level, BlockPos pos, Direction pushDirection);
}
