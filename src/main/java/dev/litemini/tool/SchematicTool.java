package dev.litemini.tool;

import org.jspecify.annotations.Nullable;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import dev.litemini.Config;
import dev.litemini.placement.Placement;
import dev.litemini.placement.Placements;

/** What the item chosen as schematic tool does when the player clicks or scrolls with it. */
public final class SchematicTool {
	private static final double REACH = 160;

	public enum Mode {
		/** Right-click moves the selected schematic. */
		PLACE,
		/** Left- and right-click pick the corners of a box to save. */
		CREATE
	}

	private final Config config;
	private final Placements placements;
	private final Selection selection;
	private Mode mode = Mode.PLACE;

	public SchematicTool(Config config, Placements placements, Selection selection) {
		this.config = config;
		this.placements = placements;
		this.selection = selection;
	}

	public Mode mode() {
		return mode;
	}

	public void setMode(Mode mode) {
		this.mode = mode;
	}

	/** With nothing loaded and nothing to save, the item stays an ordinary item. */
	public boolean active(Minecraft minecraft) {
		return minecraft.player != null
			&& !minecraft.player.isSpectator()
			&& minecraft.player.getMainHandItem().is(config.tool())
			&& (mode == Mode.CREATE || placements.selected() != null);
	}

	/** Each of these returns whether the tool used the input, so the game should ignore it. */
	public boolean leftClick(Minecraft minecraft) {
		if (!active(minecraft)) {
			return false;
		}

		BlockHitResult hit = target(minecraft);

		if (mode == Mode.CREATE && hit != null) {
			selection.setCornerA(hit.getBlockPos());
			minecraft.player.sendOverlayMessage(cornerMessage("litemini.tool.corner_a", hit.getBlockPos()));
		}

		return true;
	}

	public boolean rightClick(Minecraft minecraft) {
		if (!active(minecraft)) {
			return false;
		}

		BlockHitResult hit = target(minecraft);

		if (hit != null) {
			if (mode == Mode.CREATE) {
				selection.setCornerB(hit.getBlockPos());
				minecraft.player.sendOverlayMessage(cornerMessage("litemini.tool.corner_b", hit.getBlockPos()));
			} else {
				boolean insideClicked = minecraft.level.getBlockState(hit.getBlockPos()).canBeReplaced();
				BlockPos origin = insideClicked ? hit.getBlockPos() : hit.getBlockPos().relative(hit.getDirection());

				if (unlocked(minecraft)) {
					placements.selected().moveTo(origin);
				}
			}
		}

		return true;
	}

	public boolean scroll(Minecraft minecraft, double amount) {
		if (amount == 0 || !active(minecraft)) {
			return false;
		}

		if (minecraft.hasControlDown()) {
			mode = mode == Mode.PLACE ? Mode.CREATE : Mode.PLACE;
			return true;
		}

		if (minecraft.hasAltDown() && mode == Mode.PLACE) {
			if (unlocked(minecraft)) {
				Placement placement = placements.selected();
				Direction direction = Direction.getApproximateNearest(minecraft.player.getLookAngle());
				placement.moveTo(placement.origin().relative(direction, amount > 0 ? 1 : -1));
			}

			return true;
		}

		return false;
	}

	public void rotate(Minecraft minecraft) {
		if (active(minecraft) && mode == Mode.PLACE && unlocked(minecraft)) {
			placements.selected().rotate(minecraft.hasShiftDown() ? Rotation.COUNTERCLOCKWISE_90 : Rotation.CLOCKWISE_90, config.rotateInPlace());
		}
	}

	private boolean unlocked(Minecraft minecraft) {
		Placement placement = placements.selected();

		if (placement.locked()) {
			minecraft.player.sendOverlayMessage(Component.translatable("litemini.tool.locked", placement.name()));
		}

		return !placement.locked();
	}

	/** The block the player looks at, also far beyond normal reach. */
	private static @Nullable BlockHitResult target(Minecraft minecraft) {
		return minecraft.player.pick(REACH, 1, false) instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK ? hit : null;
	}

	private static Component cornerMessage(String key, BlockPos pos) {
		return Component.translatable(key, pos.getX(), pos.getY(), pos.getZ());
	}
}
