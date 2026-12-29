package autodrain;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.fluid.FluidState;
import net.minecraft.item.Items;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import org.lwjgl.glfw.GLFW;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;


public class AutoDrain implements ClientModInitializer {
    static Config config;
    private KeyBinding toggle;
    private ClientWorld lastWorld;

    // Su kaynagi -> ilk goruldugu tick
    private final Map<BlockPos, Long> targets = new HashMap<>();
    // Onceki tickte var olan su kaynaklari (sadece yeni konulanlar hedeflenir)
    private Set<BlockPos> knownWater = null;
    private long tick, nextPlace, ownBucketUntil;
    private int returnSlot = -1;

    @Override
    public void onInitializeClient() {
        config = Config.load();
        toggle = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.autodrain.toggle", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_R,
                KeyBinding.Category.create(Identifier.of("autodrain", "main"))));
        ClientTickEvents.END_CLIENT_TICK.register(this::onTick);
    }

    private void onTick(MinecraftClient mc) {
        ClientPlayerEntity player = mc.player;
        ClientWorld world = mc.world;
        if (player == null || world == null || mc.interactionManager == null) return;
        tick++;

        if (world != lastWorld) {
            lastWorld = world;
            knownWater = null;
            targets.clear();
            returnSlot = -1;
        }

        while (toggle.wasPressed()) {
            config.enabled = !config.enabled;
            config.save();
            player.sendMessage(Text.literal("AutoDrain: " + (config.enabled ? "ACIK" : "KAPALI")), true);
        }

        // Yerlestirmeden bir tick sonra eski slota don
        if (returnSlot >= 0 && tick >= nextPlace - config.cooldownTicks + 1) {
            player.getInventory().setSelectedSlot(returnSlot);
            returnSlot = -1;
        }

        if (mc.options.useKey.isPressed() && player.getMainHandStack().isOf(Items.WATER_BUCKET)) {
            ownBucketUntil = tick + 15;
        }

        Set<BlockPos> water = scan(player, world);
        if (knownWater != null) {
            for (BlockPos pos : water) {
                boolean own = config.ignoreOwnWater && tick <= ownBucketUntil;
                if (!knownWater.contains(pos) && !own) targets.put(pos, tick);
            }
        }
        knownWater = water;
        targets.keySet().removeIf(pos -> !water.contains(pos));

        if (!config.enabled || mc.currentScreen != null || tick < nextPlace) return;

        for (Map.Entry<BlockPos, Long> entry : targets.entrySet()) {
            BlockPos pos = entry.getKey();
            if (tick - entry.getValue() < config.delayTicks) continue;
            if (config.onlyNearCobweb && !nearCobweb(world, pos)) continue;
            if (config.onlyNearPlayer && !nearPlayer(player, world, pos)) continue;
            if (place(mc, player, world, pos)) {
                nextPlace = tick + config.cooldownTicks;
                break;
            }
        }
    }

    private Set<BlockPos> scan(ClientPlayerEntity player, ClientWorld world) {
        Set<BlockPos> found = new HashSet<>();
        // Sabit ve genis tarama: yururken eski su "yeni" sanilmasin
        int r = 8;
        BlockPos center = player.getBlockPos();
        for (BlockPos p : BlockPos.iterate(center.add(-r, -r, -r), center.add(r, r, r))) {
            FluidState fluid = world.getFluidState(p);
            if (fluid.isIn(FluidTags.WATER) && fluid.isStill()
                    && world.getBlockState(p).isOf(Blocks.WATER)) {
                found.add(p.toImmutable());
            }
        }
        return found;
    }

    private boolean nearCobweb(ClientWorld world, BlockPos pos) {
        for (BlockPos p : BlockPos.iterate(pos.add(-2, -1, -2), pos.add(2, 1, 2))) {
            if (world.getBlockState(p).isOf(Blocks.COBWEB)) return true;
        }
        return false;
    }

    private boolean nearPlayer(ClientPlayerEntity self, ClientWorld world, BlockPos pos) {
        Vec3d center = Vec3d.ofCenter(pos);
        for (PlayerEntity other : world.getPlayers()) {
            if (other == self || other.isSpectator() || !other.isAlive()) continue;
            Box box = other.getBoundingBox().expand(config.playerDistance);
            if (box.contains(center)) return true;
        }
        return false;
    }

    // Hedef nokta ayarlanan gorus acisinin icinde mi (180 = her yon)
    private boolean inView(ClientPlayerEntity player, Vec3d hit) {
        if (config.viewAngle >= 180) return true;
        Vec3d to = hit.subtract(player.getEyePos()).normalize();
        double cos = player.getRotationVec(1.0f).dotProduct(to);
        return cos >= Math.cos(Math.toRadians(config.viewAngle));
    }

    // Tiklanacak yuz gercekten gorunuyor mu (duvar arkasi / ters yuz degil)
    private boolean visible(ClientPlayerEntity player, ClientWorld world, BlockPos support, Direction side, Vec3d hit) {
        Vec3d end = hit.subtract(Vec3d.of(side.getVector()).multiply(0.01));
        BlockHitResult ray = world.raycast(new RaycastContext(player.getEyePos(), end,
                RaycastContext.ShapeType.OUTLINE, RaycastContext.FluidHandling.NONE, player));
        return ray.getType() == HitResult.Type.BLOCK
                && ray.getBlockPos().equals(support) && ray.getSide() == side;
    }

    private boolean place(MinecraftClient mc, ClientPlayerEntity player, ClientWorld world, BlockPos water) {
        int slot = -1;
        for (int i = 0; i < 9; i++) {
            if (player.getInventory().getStack(i).isOf(Items.COBWEB)) { slot = i; break; }
        }
        if (slot < 0) return false;

        // Suyun yanindaki bir blogun yuzune tikla (mevcut orumcek agi da olur)
        for (Direction dir : Direction.values()) {
            BlockPos support = water.offset(dir);
            BlockState state = world.getBlockState(support);
            if (state.isReplaceable() || state.getOutlineShape(world, support).isEmpty()) continue;

            Direction side = dir.getOpposite();
            Vec3d hit = Vec3d.ofCenter(support).add(Vec3d.of(side.getVector()).multiply(0.5));
            if (player.getEyePos().distanceTo(hit) > Math.min(config.range, player.getBlockInteractionRange())) continue;
            if (!inView(player, hit)) continue;
            if (config.lineOfSight && !visible(player, world, support, side, hit)) continue;

            int previous = player.getInventory().getSelectedSlot();
            player.getInventory().setSelectedSlot(slot);
            var result = mc.interactionManager.interactBlock(player, Hand.MAIN_HAND,
                    new BlockHitResult(hit, side, support, false));
            if (result.isAccepted()) player.swingHand(Hand.MAIN_HAND);
            if (config.switchBack && previous != slot && returnSlot < 0) returnSlot = previous;
            return result.isAccepted();
        }
        return false;
    }
}
