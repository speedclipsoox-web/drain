package autodrain;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.block.BedBlock;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.ButtonBlock;
import net.minecraft.block.DoorBlock;
import net.minecraft.block.FenceGateBlock;
import net.minecraft.block.LeverBlock;
import net.minecraft.block.TrapdoorBlock;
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
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;


public class AutoDrain implements ClientModInitializer {
    static Config config;
    private KeyBinding toggle, listKey;
    private final Map<BlockPos, String> waterOwner = new HashMap<>(); // suyu kim koydu (tahmin)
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
    private final Map<BlockPos, Long> washedAt = new HashMap<>();
    private int returnSlot = -1;
    private int usedSlot = -1;
    private boolean hadWaterBucket;

    @Override
    public void onInitializeClient() {
        config = Config.load();
        toggle = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.autodrain.toggle", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_R,
                KeyBinding.Category.create(Identifier.of("autodrain", "main"))));
        listKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.autodrain.list", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_UNKNOWN,
                toggle.getCategory()));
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
            waterOwner.clear();
            myWebs.clear();
            washedAt.clear();
            knownWebs = null;
            returnSlot = -1;
        }

        while (toggle.wasPressed()) {
            config.enabled = !config.enabled;
            config.save();
            player.sendMessage(Text.literal("AutoDrain: " + (config.enabled ? "ACIK" : "KAPALI")), true);
        }

        // Baktigin oyuncuyu listeye ekle / listeden cikar
        while (listKey.wasPressed()) {
            if (mc.targetedEntity instanceof PlayerEntity other) {
                String name = other.getName().getString();
                boolean listed = config.isListed(name);
                if (listed) config.removePlayer(name); else config.addPlayer(name);
                config.save();
                player.sendMessage(Text.literal("AutoDrain: " + name
                        + (listed ? " listeden çıkarıldı" : " listeye eklendi")), true);
            }
        }

        // Yerlestirmeden bir tick sonra eski slota don
        if (returnSlot >= 0 && tick >= nextPlace - config.cooldownTicks + 1) {
            if (player.getInventory().getSelectedSlot() == usedSlot) {
                player.getInventory().setSelectedSlot(returnSlot);
            }
            returnSlot = -1;
        }

        boolean waterBucket = player.getMainHandStack().isOf(Items.WATER_BUCKET);
        boolean emptied = hadWaterBucket && player.getMainHandStack().isOf(Items.BUCKET);
        if (emptied || (waterBucket && mc.options.useKey.isPressed() && player.handSwinging)) {
            ownBucketUntil = tick + 6;
        }
        hadWaterBucket = waterBucket;

        // Ag sadece elinde ag varken elini salladiysan (koyduysan) senin sayilir
        if (player.handSwinging && (player.getMainHandStack().isOf(Items.COBWEB)
                || player.getOffHandStack().isOf(Items.COBWEB))) {
            holdingWebUntil = tick + 5;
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
                String owner = guessOwner(player, world, pos);
                if (owner != null) waterOwner.put(pos, owner);
            }
        }
        knownWater = water;
        lastCenter = center.toImmutable();
        targets.keySet().removeIf(pos -> !water.contains(pos));
        ownWater.retainAll(water);
        waterOwner.keySet().retainAll(water);
        // Mod kapaliyken konulan sular "eski su" olur
        if (!config.enabled) targets.clear();

        if (!config.enabled || mc.currentScreen != null || tick < nextPlace) return;
        if (!player.isAlive() || player.isSpectator()) return;
        if (mc.interactionManager.isBreakingBlock()) return; // kazarken slot degistirme
        if (config.pauseWhileUsing && player.isUsingItem()) return;
        if (config.weaponOnly && !holdingWeapon(player)) return;

        List<BlockPos> order = new ArrayList<>(config.coverOld ? water : targets.keySet());
        order.sort(Comparator.comparingDouble(pos -> priority(player, pos)));
        for (BlockPos pos : order) {
            if (tick - targets.getOrDefault(pos, 0L) < config.delayTicks) continue;
            if (config.ignoreOwnWater && ownWater.contains(pos)) continue;
            if (!allowedByList(player, world, pos)) continue;
            if (!wanted(player, world, pos)) continue;
            if (place(mc, player, world, pos)) {
                nextPlace = tick + config.cooldownTicks;
                myWebs.put(pos, tick);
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

    // Kucuk deger once: aglarina en yakin, sonra sana en yakin su
    private double priority(ClientPlayerEntity player, BlockPos water) {
        double web = 100;
        for (BlockPos p : myWebs.keySet()) web = Math.min(web, p.getSquaredDistance(water));
        return web * 1000 + player.getEyePos().squaredDistanceTo(Vec3d.ofCenter(water));
    }

    private boolean wanted(ClientPlayerEntity self, ClientWorld world, BlockPos water) {
        if (config.onlyThreat) {
            if (!wouldBreakWeb(world, water)) return false;
        } else if (config.ownWebsOnly && !nearMyWeb(water)) {
            return false;
        }
        if (!config.needPlayer) return true;
        return playerNear(world, Vec3d.ofCenter(water));
    }

    // Kendin ve takim arkadaslarin rakip sayilmaz
    private boolean playerNear(ClientWorld world, Vec3d point) {
        ClientPlayerEntity self = MinecraftClient.getInstance().player;
        for (PlayerEntity other : world.getPlayers()) {
            if (other == self || other.isSpectator() || !other.isAlive()) continue;
            if (self != null && self.isTeammate(other)) continue;
            // Beyaz listedekiler rakip sayilmaz
            if (config.listMode == Config.ListMode.BEYAZ && config.isListed(other.getName().getString())) continue;
            if (other.getBoundingBox().expand(config.playerDistance).contains(point)) return true;
        }
        return false;
    }

    private boolean allowedByList(ClientPlayerEntity self, ClientWorld world, BlockPos water) {
        if (config.listMode == Config.ListMode.KAPALI) return true;
        String owner = waterOwner.get(water);
        if (owner == null) owner = guessOwner(self, world, water);
        boolean listed = owner != null && config.isListed(owner);
        return config.listMode == Config.ListMode.BEYAZ ? !listed : listed;
    }

    // Oyun suyu kimin koydugunu soylemez: once elinde kova olan, sonra suya en cok bakan oyuncu
    private String guessOwner(ClientPlayerEntity self, ClientWorld world, BlockPos water) {
        Vec3d center = Vec3d.ofCenter(water);
        String best = null;
        double bestScore = -10;
        for (PlayerEntity other : world.getPlayers()) {
            if (other == self || other.isSpectator() || !other.isAlive()) continue;
            Vec3d to = center.subtract(other.getEyePos());
            if (to.length() > 6) continue;
            boolean bucket = other.getMainHandStack().isOf(Items.BUCKET)
                    || other.getMainHandStack().isOf(Items.WATER_BUCKET)
                    || other.getOffHandStack().isOf(Items.BUCKET)
                    || other.getOffHandStack().isOf(Items.WATER_BUCKET);
            double score = (bucket ? 3 : 0) + other.getRotationVec(1.0f).dotProduct(to.normalize());
            if (score > bestScore) {
                bestScore = score;
                best = other.getName().getString();
            }
        }
        return best;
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
            for (Direction dir : flowDirections(world, pos)) {
                BlockPos next = pos.offset(dir);
                if (canFlowInto(world, next) && spread.putIfAbsent(next, dist + 1) == null) queue.add(next);
            }
        }
        return false;
    }

    // En yakin cukura (4 blok icinde) giden yonler; cukur yoksa dort yon
    private List<Direction> flowDirections(ClientWorld world, BlockPos pos) {
        List<Direction> result = new ArrayList<>();
        int best = 1000;
        for (Direction dir : Direction.Type.HORIZONTAL) {
            BlockPos next = pos.offset(dir);
            if (!canFlowInto(world, next)) continue;
            int distance = dropDistance(world, next, pos);
            if (distance < best) {
                best = distance;
                result.clear();
            }
            if (distance == best) result.add(dir);
        }
        return result;
    }

    private int dropDistance(ClientWorld world, BlockPos start, BlockPos source) {
        Set<BlockPos> seen = new HashSet<>();
        seen.add(source);
        seen.add(start);
        List<BlockPos> layer = List.of(start);
        for (int step = 1; step <= 4 && !layer.isEmpty(); step++) {
            List<BlockPos> nextLayer = new ArrayList<>();
            for (BlockPos pos : layer) {
                if (canFlowInto(world, pos.down())) return step;
                for (Direction dir : Direction.Type.HORIZONTAL) {
                    BlockPos next = pos.offset(dir);
                    if (canFlowInto(world, next) && seen.add(next)) nextLayer.add(next);
                }
            }
            layer = nextLayer;
        }
        return 1000;
    }

    private boolean canFlowInto(ClientWorld world, BlockPos pos) {
        BlockState state = world.getBlockState(pos);
        return state.isReplaceable() || state.isOf(Blocks.COBWEB);
    }

    private boolean isTargetWeb(ClientWorld world, BlockPos pos) {
        boolean web = world.getBlockState(pos).isOf(Blocks.COBWEB);
        // Su senin agini coktan yikadiysa da orasi korunmaya deger
        boolean washed = myWebs.containsKey(pos) && world.getFluidState(pos).isIn(FluidTags.WATER);
        boolean target = washed || (web && (!config.ownWebsOnly || myWebs.containsKey(pos)));
        return target && (!config.needPlayer || playerNear(world, Vec3d.ofCenter(pos)));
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
        myWebs.entrySet().removeIf(e -> {
            BlockPos pos = e.getKey();
            if (tick - e.getValue() > 1200) return true;
            if (world.getBlockState(pos).isOf(Blocks.COBWEB)) {
                washedAt.remove(pos);
                return false;
            }
            if (!world.getFluidState(pos).isIn(FluidTags.WATER)) return true; // kirilmis
            return tick - washedAt.computeIfAbsent(pos, k -> tick) > 40;      // 2 sn once yikanmis
        });
        washedAt.keySet().retainAll(myWebs.keySet());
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
        Hand hand = Hand.MAIN_HAND;
        int slot = -1;
        if (player.getOffHandStack().isOf(Items.COBWEB)) {
            hand = Hand.OFF_HAND; // slot degistirmeye gerek yok
        } else {
            for (int i = 0; i < 9; i++) {
                if (player.getInventory().getStack(i).isOf(Items.COBWEB)) { slot = i; break; }
            }
            if (slot < 0) return false;
        }

        BlockHitResult target = findFace(player, world, water);
        if (target == null) return false;

        int previous = player.getInventory().getSelectedSlot();
        if (slot >= 0) player.getInventory().setSelectedSlot(slot);
        var result = mc.interactionManager.interactBlock(player, hand, target);
        if (result.isAccepted()) player.swingHand(hand);
        if (slot >= 0 && config.switchBack && previous != slot) {
            if (returnSlot < 0) returnSlot = previous;
            usedSlot = slot;
        }
        return result.isAccepted();
    }

    // Suyun yanindaki bloklardan tiklanabilecek, bakisina en yakin yuzu sec
    private BlockHitResult findFace(ClientPlayerEntity player, ClientWorld world, BlockPos water) {
        double reach = Math.min(config.range, player.getBlockInteractionRange());
        Vec3d eye = player.getEyePos();
        Vec3d look = player.getRotationVec(1.0f);
        BlockHitResult best = null;
        double bestScore = -2;

        for (Direction dir : Direction.values()) {
            BlockPos support = water.offset(dir);
            BlockState state = world.getBlockState(support);
            if (state.isReplaceable() || state.getOutlineShape(world, support).isEmpty()) continue;
            if (!player.isSneaking() && opensOnClick(world, support, state)) continue;

            Direction side = dir.getOpposite();
            Vec3d normal = Vec3d.of(side.getVector());
            Vec3d face = Vec3d.ofCenter(support).add(normal.multiply(0.5));
            // Yuzun ortasi ve kenarlara yakin 4 nokta: kismen gorunen yuzler de bulunur
            Direction.Axis axis = side.getAxis();
            Vec3d u = axis == Direction.Axis.X ? new Vec3d(0, 0.35, 0) : new Vec3d(0.35, 0, 0);
            Vec3d v = axis == Direction.Axis.Z ? new Vec3d(0, 0.35, 0) : new Vec3d(0, 0, 0.35);
            for (Vec3d hit : new Vec3d[]{face, face.add(u), face.subtract(u), face.add(v), face.subtract(v)}) {
                if (eye.distanceTo(hit) > reach || !inView(player, hit)) continue;
                if (config.lineOfSight && !visible(player, world, support, side, hit)) continue;
                if (playerInWay(player, world, eye, hit)) continue; // baska noktada bosluk olabilir
                double score = look.dotProduct(hit.subtract(eye).normalize());
                if (score > bestScore) {
                    bestScore = score;
                    best = new BlockHitResult(hit, side, support, false);
                }
            }
        }
        return best;
    }

    // Gozunle hedef nokta arasinda bir oyuncu var mi
    private boolean playerInWay(ClientPlayerEntity self, ClientWorld world, Vec3d eye, Vec3d hit) {
        for (PlayerEntity other : world.getPlayers()) {
            if (other == self || other.isSpectator() || !other.isAlive()) continue;
            if (other.getBoundingBox().raycast(eye, hit).isPresent()) return true;
        }
        return false;
    }

    // Sag tikla acilan bloklara tiklama: ag koymak yerine sandik/kapi acilir
    private boolean opensOnClick(ClientWorld world, BlockPos pos, BlockState state) {
        Block block = state.getBlock();
        return state.hasBlockEntity() || state.createScreenHandlerFactory(world, pos) != null
                || block instanceof DoorBlock || block instanceof TrapdoorBlock
                || block instanceof FenceGateBlock || block instanceof ButtonBlock
                || block instanceof LeverBlock || block instanceof BedBlock;
    }

}
