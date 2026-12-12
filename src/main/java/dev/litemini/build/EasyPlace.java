package dev.litemini.build;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import org.jspecify.annotations.Nullable;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CrossCollisionBlock;
import net.minecraft.world.level.block.FlowerPotBlock;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.NoteBlock;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.TransparentBlock;
import net.minecraft.world.level.block.WallBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import dev.litemini.material.BlockCost;
import dev.litemini.placement.Placement;
import dev.litemini.placement.Placements;
import dev.litemini.placement.StateMatch;

/**
 * Right-click a ghost block and the right item goes in the right place, the right way round. It only does what the
 * player could have done by hand, so it works on servers too.
 */
public final class EasyPlace {
	/** Spots on a block face worth trying: the middle, then near each edge, for slabs, stairs and door hinges. */
	private static final double[][] FACE_SPOTS = {{0.5, 0.5}, {0.5, 0.25}, {0.5, 0.75}, {0.25, 0.5}, {0.75, 0.5}};

	private final Placements placements;
	/** Still the same press that started on a ghost block. Until it ends, it does nothing but easy place. */
	private boolean sweeping;

	public EasyPlace(Placements placements) {
		this.placements = placements;
	}

	/**
	 * @param wanted what one click should lead to, not necessarily the finished block
	 * @param useOn  the item is used on the block that is there, like a flower on a pot, instead of placed
	 */
	private record Target(BlockPos pos, BlockState wanted, Item item, boolean useOn) {
	}

	public void tick(Minecraft minecraft) {
		sweeping &= minecraft.options.keyUse.isDown();
	}

	/** Returns false when this has nothing to do with the schematic, so the click should do what it normally does. */
	public boolean rightClick(Minecraft minecraft) {
		LocalPlayer player = minecraft.player;

		if (player.isSpectator() || player.isHandsBusy() || player.isUsingItem()) {
			return false;
		}

		Target target = findTarget(minecraft.level, player);

		if (target == null) {
			// Going along a wall passes blocks that are done. The normal click would put another block against those.
			return sweeping || refuseStrayBlock(minecraft, player);
		}

		sweeping = true;

		if (!takeInHand(minecraft, player, target.item)) {
			player.sendOverlayMessage(Component.translatable("litemini.easy_place.no_item", new ItemStack(target.item).getHoverName()));
			return true;
		}

		boolean ownWorld = minecraft.getSingleplayerServer() != null;
		BlockHitResult click = findClick(player, target, ownWorld);

		if (click == null) {
			explain(player, target);
			return true;
		}

		if (ownWorld && !target.useOn) {
			ExactState.wish(target.pos, target.wanted);
		} else {
			// The server decides by the direction it knows, which is a tick old. The game would send this anyway, just later.
			player.connection.send(new ServerboundMovePlayerPacket.Rot(player.getYRot(), player.getXRot(), player.onGround(), player.horizontalCollision));
		}

		SwingAnimation animation = player.getMainHandItem().getInteractAnimation();
		InteractionResult result = minecraft.gameMode.useItemOn(player, InteractionHand.MAIN_HAND, click);

		if (result.consumesAction()) {
			player.swing(InteractionHand.MAIN_HAND, animation, false);
			player.itemUsed(InteractionHand.MAIN_HAND);
		} else {
			ExactState.forget(target.pos);
		}

		return true;
	}

	/** Stops a click that would put a block where the schematic has none, unless the player sneaks. */
	private boolean refuseStrayBlock(Minecraft minecraft, LocalPlayer player) {
		if (player.isSecondaryUseActive() || !(minecraft.hitResult instanceof BlockHitResult hit) || hit.getType() == HitResult.Type.MISS) {
			return false;
		}

		InteractionHand hand = player.getMainHandItem().getItem() instanceof BlockItem ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND;
		ItemStack stack = player.getItemInHand(hand);

		if (!(stack.getItem() instanceof BlockItem) || !isPlainBlock(player, hit.getBlockPos())) {
			return false;
		}

		BlockPos pos = new BlockPlaceContext(player, hand, stack, hit).getClickedPos();
		boolean near = false;

		for (Placement placement : placements.all()) {
			if (placement.visible() && placement.dimension() == player.level().dimension() && placement.placed().bounds().inflatedBy(1).isInside(pos)) {
				// Where schematics touch, the one that does have a block here explains best.
				if (!placement.shows(pos) && !placement.placed().stateAt(pos).isAir()) {
					player.sendOverlayMessage(Component.translatable("litemini.easy_place.other_layer", pos.getY() - placement.placed().bounds().minY() + 1));
					return true;
				}

				near = true;
			}
		}

		if (near) {
			player.sendOverlayMessage(Component.translatable("litemini.easy_place.stray"));
		}

		return near;
	}

	/** Clicking this with a block in hand can only mean putting the block against it. */
	private static boolean isPlainBlock(LocalPlayer player, BlockPos pos) {
		BlockState state = player.level().getBlockState(pos);
		return state.canBeReplaced()
			|| isSafeToClick(player, pos)
			|| state.getBlock() instanceof StairBlock
			|| state.getBlock() instanceof SlabBlock
			|| state.getBlock() instanceof WallBlock
			|| state.getBlock() instanceof CrossCollisionBlock
			|| state.getBlock() instanceof TransparentBlock;
	}

	private static void explain(LocalPlayer player, Target target) {
		Component name = new ItemStack(target.item).getHoverName();
		Direction direction = findDirectionToFace(player, target);
		player.sendOverlayMessage(
			direction == null
				? Component.translatable("litemini.easy_place.cannot", name)
				: Component.translatable("litemini.easy_place.turn", Component.translatable("litemini.direction." + direction.getSerializedName()), name)
		);
	}

	private @Nullable Target findTarget(ClientLevel level, LocalPlayer player) {
		Placement selected = placements.selected();
		// Where schematics overlap, the one the player is working on wins.
		List<Placement> candidates = placements.all()
			.stream()
			.filter(placement -> placement.visible() && placement.dimension() == level.dimension())
			.sorted(Comparator.comparing(placement -> placement != selected))
			.toList();

		if (candidates.isEmpty()) {
			return null;
		}

		double reach = player.blockInteractionRange();
		Vec3 eye = player.getEyePosition();
		Vec3 farthest = eye.add(player.getLookAngle().scale(reach));
		Vec3 real = findRealBlock(level, player, eye, farthest);
		// The block that is really there ends the search, but is itself still a candidate: it may be half a slab.
		Vec3 end = real == null ? farthest : real.add(player.getLookAngle().scale(0.01));

		Target[] nearMiss = new Target[1];
		Target exact = BlockGetter.traverseBlocks(eye, end, level, (world, pos) -> {
			for (Placement placement : candidates) {
				Target target = targetAt(level, placement, pos);

				if (target != null) {
					if (pointsAt(placement.placed().stateAt(pos), level.getBlockState(pos), pos, eye, end)) {
						return target;
					}

					nearMiss[0] = target;
				}
			}

			return null;
		}, world -> null);
		// Thin shapes are hard to hit. If the player points just past one, they most likely still mean it.
		return exact != null ? exact : nearMiss[0];
	}

	/** Where the player's view ends. Unlike in the normal game, that is not at a tuft of grass. */
	private static @Nullable Vec3 findRealBlock(ClientLevel level, LocalPlayer player, Vec3 eye, Vec3 farthest) {
		return BlockGetter.traverseBlocks(eye, farthest, level, (world, pos) -> {
			BlockState state = world.getBlockState(pos);

			if (state.canBeReplaced()) {
				return null;
			}

			BlockHitResult hit = state.getShape(world, pos, CollisionContext.of(player)).clip(eye, farthest, pos);
			return hit == null ? null : hit.getLocation();
		}, world -> null);
	}

	private static @Nullable Target targetAt(ClientLevel level, Placement placement, BlockPos pos) {
		if (!placement.shows(pos)) {
			return null;
		}

		BlockState wanted = placement.placed().stateAt(pos);

		if (wanted.isAir() || wanted.getBlock() instanceof LiquidBlock) {
			return null;
		}

		BlockState actual = level.getBlockState(pos);
		boolean needsMore = StateMatch.needsMore(wanted, actual);
		boolean needsPlant = wanted.getBlock() instanceof FlowerPotBlock && actual.is(Blocks.FLOWER_POT) && !wanted.is(actual.getBlock());

		if (StateMatch.of(wanted, actual) != StateMatch.MISSING && !needsMore && !needsPlant) {
			return null;
		}

		BlockPos basePos = pos.immutable();

		if (BlockCost.isSecondHalf(wanted)) {
			basePos = otherHalf(wanted, basePos);
			wanted = placement.placed().stateAt(basePos);

			if (BlockCost.isSecondHalf(wanted) || StateMatch.of(wanted, level.getBlockState(basePos)) != StateMatch.MISSING) {
				return null;
			}
		}

		List<BlockCost> cost = placement.placed().cost(wanted);

		if (cost.isEmpty()) {
			return null;
		}

		if (needsPlant) {
			return new Target(basePos, wanted, cost.getLast().item(), true);
		}

		if (cost.size() > 1 && wanted.getBlock() instanceof FlowerPotBlock) {
			wanted = Blocks.FLOWER_POT.defaultBlockState();
		}

		return new Target(basePos, needsMore ? wanted : StateMatch.firstStep(wanted), cost.getFirst().item(), false);
	}

	private static boolean pointsAt(BlockState wanted, BlockState actual, BlockPos pos, Vec3 eye, Vec3 end) {
		VoxelShape ghost = wanted.getShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
		// For a slab or candle that needs another one, pointing at the one that is there counts too.
		VoxelShape shape = Shapes.or(ghost.isEmpty() ? Shapes.block() : ghost, actual.getShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO));
		return shape.clip(eye, end, pos) != null || shape.bounds().move(pos).contains(eye);
	}

	private static BlockPos otherHalf(BlockState secondHalf, BlockPos pos) {
		return secondHalf.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)
			? pos.below()
			: pos.relative(secondHalf.getValue(BlockStateProperties.HORIZONTAL_FACING).getOpposite());
	}

	/** Looks in the hotbar, then the rest of the inventory. In creative a missing item is simply added. */
	private static boolean takeInHand(Minecraft minecraft, LocalPlayer player, Item item) {
		Inventory inventory = player.getInventory();

		if (player.getMainHandItem().is(item)) {
			return true;
		}

		List<ItemStack> items = inventory.getNonEquipmentItems();

		for (int slot = 0; slot < items.size(); slot++) {
			if (items.get(slot).is(item)) {
				if (Inventory.isHotbarSlot(slot)) {
					inventory.setSelectedSlot(slot);
				} else {
					int target = inventory.getSuitableHotbarSlot();
					inventory.setSelectedSlot(target);
					minecraft.gameMode.handleContainerInput(player.inventoryMenu.containerId, slot, target, ContainerInput.SWAP, player);
				}

				return true;
			}
		}

		if (player.hasInfiniteMaterials()) {
			int slot = inventory.getSuitableHotbarSlot();
			inventory.setSelectedSlot(slot);
			inventory.setItem(slot, new ItemStack(item));
			minecraft.gameMode.handleCreativeModeItemAdd(inventory.getItem(slot), InventoryMenu.USE_ROW_SLOT_START + slot);
			return true;
		}

		return false;
	}

	/** Tries every sensible way to click until one gives the block the schematic wants. */
	private static @Nullable BlockHitResult findClick(LocalPlayer player, Target target, boolean anyDirection) {
		ItemStack stack = player.getMainHandItem();

		if (target.useOn || !(stack.getItem() instanceof BlockItem blockItem)) {
			return hit(target.pos, Direction.UP, FACE_SPOTS[0]);
		}

		BlockState actual = player.level().getBlockState(target.pos);

		for (BlockHitResult hit : waysToClick(player, target.pos)) {
			BlockPlaceContext context = new BlockPlaceContext(player, InteractionHand.MAIN_HAND, stack, hit);

			if (context.canPlace() && context.getClickedPos().equals(target.pos)) {
				BlockState placed = ((PlacementPreview) blockItem).litemini$placementState(context);

				if (anyDirection) {
					placed = ExactState.turn(context, placed, target.wanted);
				}

				if (placed != null && isRight(target, actual, placed)) {
					return hit;
				}
			}
		}

		return null;
	}

	/** Finds out which way the player would have to look, by trying all six without really turning. */
	private static @Nullable Direction findDirectionToFace(LocalPlayer player, Target target) {
		float yaw = player.getYRot();
		float pitch = player.getXRot();

		try {
			for (Direction direction : Direction.values()) {
				player.setYRot(direction.getAxis().isHorizontal() ? direction.toYRot() : yaw);
				player.setXRot(direction == Direction.UP ? -90 : direction == Direction.DOWN ? 90 : 0);

				if (findClick(player, target, false) != null) {
					return direction;
				}
			}

			return null;
		} finally {
			player.setYRot(yaw);
			player.setXRot(pitch);
		}
	}

	private static boolean isRight(Target target, BlockState actual, BlockState placed) {
		if (placed.is(actual.getBlock()) && StateMatch.needsMore(target.wanted, actual)) {
			return StateMatch.count(placed) == StateMatch.count(actual) + 1;
		}

		if (!placed.is(target.wanted.getBlock())) {
			// Farmland starts as dirt, so there the item can never give the final block. A standing torch for a wall torch is just wrong.
			return target.wanted.getBlock().asItem() != target.item;
		}

		return StateMatch.sameOrientation(target.wanted, placed);
	}

	private static List<BlockHitResult> waysToClick(LocalPlayer player, BlockPos target) {
		List<BlockHitResult> ways = new ArrayList<>();

		// Clicking a neighbour is what a player would do, so servers like it best.
		for (Direction side : Direction.values()) {
			BlockPos neighbour = target.relative(side);

			if (isSafeToClick(player, neighbour)) {
				for (double[] spot : FACE_SPOTS) {
					ways.add(hit(neighbour, side.getOpposite(), spot));
				}
			}
		}

		for (Direction face : Direction.values()) {
			for (double[] spot : FACE_SPOTS) {
				ways.add(hit(target, face, spot));
			}
		}

		return ways;
	}

	/** Solid, and nothing happens when you right-click it. */
	private static boolean isSafeToClick(LocalPlayer player, BlockPos pos) {
		BlockState state = player.level().getBlockState(pos);
		return state.isSolidRender()
			&& !state.hasBlockEntity()
			&& state.getMenuProvider(player.level(), pos) == null
			&& !(state.getBlock() instanceof NoteBlock)
			&& !(state.getBlock() instanceof RespawnAnchorBlock);
	}

	private static BlockHitResult hit(BlockPos pos, Direction face, double[] spot) {
		double depth = face.getAxisDirection() == Direction.AxisDirection.POSITIVE ? 1 : 0;
		Vec3 inside = switch (face.getAxis()) {
			case X -> new Vec3(depth, spot[1], spot[0]);
			case Y -> new Vec3(spot[0], depth, spot[1]);
			case Z -> new Vec3(spot[0], spot[1], depth);
		};
		return new BlockHitResult(inside.add(Vec3.atLowerCornerOf(pos)), face, pos, false);
	}
}
