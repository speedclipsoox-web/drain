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
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.tag.ItemTags;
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

import java.util.ArrayDeque;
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
    private BlockPos lastCenter;                       // onceki taramanin merkezi
    private final Set<BlockPos> ownWater = new HashSet<>();
    private long tick, nextPlace, ownBucketUntil, holdingWebUntil;
    // Senin (veya modun) koydugu aglar -> koyuldugu tick. 60 sn hatirlanir.
    private final Map<BlockPos, Long> myWebs = new HashMap<>();
    private Set<BlockPos> knownWebs = null;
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
            ownWater.clear();
            myWebs.clear();
            knownWebs = null;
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

        if (player.getMainHandStack().isOf(Items.COBWEB) || player.getOffHandStack().isOf(Items.COBWEB)) {
            holdingWebUntil = tick + 10;
        }
        trackWebs(player, world);

        Set<BlockPos> water = scan(player, world);
        BlockPos center = player.getBlockPos();
        if (knownWater != null) {
            for (BlockPos pos : water) {
                // Yurudugun icin taramaya yeni giren su "yeni konulmus" sayilmaz
                if (knownWater.contains(pos) || !pos.isWithinDistance(lastCenter, 7)) continue;
                if (tick <= ownBucketUntil) ownWater.add(pos);
                targets.put(pos, tick);
            }
        }
        knownWater = water;
        lastCenter = center.toImmutable();
        targets.keySet().removeIf(pos -> !water.contains(pos));
        // Mod kapaliyken konulan sular "eski su" olur
        if (!config.enabled) targets.clear();

        if (!config.enabled || mc.currentScreen != null || tick < nextPlace) return;
        if (config.pauseWhileUsing && player.isUsingItem()) return;
        if (config.weaponOnly && !holdingWeapon(player)) return;

        for (BlockPos pos : config.coverOld ? water : targets.keySet()) {
            if (tick - targets.getOrDefault(pos, 0L) < config.delayTicks) continue;
            if (config.ignoreOwnWater && ownWater.contains(pos)) continue;
            if (!wanted(player, world, pos)) continue;
            if (place(mc, player, world, pos)) {
                nextPlace = tick + config.cooldownTicks;
                holdingWebUntil = tick + 10;
                if (config.notify) player.sendMessage(Text.literal("AutoDrain: su kapatıldı"), true);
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

    private boolean wanted(ClientPlayerEntity self, ClientWorld world, BlockPos water) {
        if (config.onlyThreat) {
            if (!wouldBreakWeb(world, water)) return false;
        } else if (config.ownWebsOnly && !nearMyWeb(water)) {
            return false;
        }
        if (!config.needPlayer) return true;
        Vec3d center = Vec3d.ofCenter(water);
        for (PlayerEntity other : world.getPlayers()) {
            if (other == self || other.isSpectator() || !other.isAlive()) continue;
            if (other.getBoundingBox().expand(config.playerDistance).contains(center)) return true;
        }
        return false;
    }

    // Suyun akisini taklit eder: once asagi, altı doluysa yana en fazla 7 blok
    private boolean wouldBreakWeb(ClientWorld world, BlockPos source) {
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        Map<BlockPos, Integer> spread = new HashMap<>(); // pos -> yana akis mesafesi
        queue.add(source);
        spread.put(source, 0);
        while (!queue.isEmpty()) {
            BlockPos pos = queue.poll();
            if (isTargetWeb(world, pos)) return true;
            int dist = spread.get(pos);
            BlockPos below = pos.down();
            if (source.getY() - below.getY() <= 8 && canFlowInto(world, below)) {
                if (spread.putIfAbsent(below, 0) == null) queue.add(below);
                continue;
            }
            if (dist >= 7) continue;
            for (Direction dir : Direction.Type.HORIZONTAL) {
                BlockPos next = pos.offset(dir);
                if (canFlowInto(world, next) && spread.putIfAbsent(next, dist + 1) == null) queue.add(next);
            }
        }
        return false;
    }

    private boolean canFlowInto(ClientWorld world, BlockPos pos) {
        BlockState state = world.getBlockState(pos);
        return state.isReplaceable() || state.isOf(Blocks.COBWEB);
    }

    private boolean isTargetWeb(ClientWorld world, BlockPos pos) {
        if (!world.getBlockState(pos).isOf(Blocks.COBWEB)) return false;
        return !config.ownWebsOnly || myWebs.containsKey(pos);
    }

    private boolean nearMyWeb(BlockPos water) {
        double max = config.webDistance * config.webDistance;
        for (BlockPos web : myWebs.keySet()) {
            if (web.getSquaredDistance(water) <= max) return true;
        }
        return false;
    }

    // Elinde ag varken yakinda beliren yeni aglari "benim" say
    private void trackWebs(ClientPlayerEntity player, ClientWorld world) {
        Set<BlockPos> webs = new HashSet<>();
        BlockPos center = player.getBlockPos();
        for (BlockPos p : BlockPos.iterate(center.add(-8, -8, -8), center.add(8, 8, 8))) {
            if (world.getBlockState(p).isOf(Blocks.COBWEB)) webs.add(p.toImmutable());
        }
        if (knownWebs != null && tick <= holdingWebUntil) {
            for (BlockPos p : webs) {
                if (!knownWebs.contains(p) && p.getSquaredDistance(center) <= 36) myWebs.put(p, tick);
            }
        }
        knownWebs = webs;
        myWebs.values().removeIf(placed -> tick - placed > 1200);
    }

    private boolean holdingWeapon(ClientPlayerEntity player) {
        ItemStack held = player.getMainHandStack();
        return held.isIn(ItemTags.SWORDS) || held.isIn(ItemTags.AXES)
                || held.isOf(Items.MACE) || held.isOf(Items.COBWEB);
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
