package com.xiaolizi.companion;

import net.minecraft.core.NonNullList;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.UUID;

/**
 * 玩家的尸体。
 *
 * <p>它故意<b>不是</b> LivingEntity：没有 aiStep、没有 walkAnimation、没有挥手/视角数据，
 * 所以 Fresh Move、Fresh Animations 这类按 {@code minecraft:player} 实体驱动的资源包
 * 完全找不到可以动手的字段。渲染时只读取一次皮肤，然后画一具固定姿态的人形。
 */
public class CorpseEntity extends net.minecraft.world.entity.Entity {

    /** 54 格（6 排箱子界面），前 36 格是背包，后面依次是护甲与副手。 */
    public static final int SLOTS = 54;

    private static final EntityDataAccessor<String> DATA_OWNER_NAME =
            SynchedEntityData.defineId(CorpseEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<String> DATA_OWNER_UUID =
            SynchedEntityData.defineId(CorpseEntity.class, EntityDataSerializers.STRING);

    public final NonNullList<ItemStack> items = NonNullList.withSize(SLOTS, ItemStack.EMPTY);
    public int storedXp;
    public String ownerName = "";
    public UUID ownerUuid = new UUID(0L, 0L);
    public long expireAt;

    public CorpseEntity(EntityType<? extends CorpseEntity> type, Level level) {
        super(type, level);
        this.setNoGravity(true);
        this.noPhysics = true;
    }

    public void setup(String name, UUID uuid, long expireAt) {
        this.ownerName = name == null ? "" : name;
        this.ownerUuid = uuid == null ? new UUID(0L, 0L) : uuid;
        this.expireAt = expireAt;
        this.getEntityData().set(DATA_OWNER_NAME, this.ownerName);
        this.getEntityData().set(DATA_OWNER_UUID, this.ownerUuid.toString());
    }

    public String displayOwner() {
        String synced = this.getEntityData().get(DATA_OWNER_NAME);
        if (synced != null && !synced.isEmpty()) return synced;
        return ownerName;
    }

    public UUID displayUuid() {
        String synced = this.getEntityData().get(DATA_OWNER_UUID);
        if (synced != null && !synced.isEmpty()) {
            try {
                return UUID.fromString(synced);
            } catch (Throwable ignored) {
            }
        }
        return ownerUuid;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(DATA_OWNER_NAME, "");
        builder.define(DATA_OWNER_UUID, "");
    }

    @Override
    protected void readAdditionalSaveData(ValueInput input) {
        this.ownerName = input.getStringOr("OwnerName", "");
        String uuid = input.getStringOr("OwnerUuid", "");
        try {
            this.ownerUuid = uuid.isEmpty() ? new UUID(0L, 0L) : UUID.fromString(uuid);
        } catch (Throwable ignored) {
            this.ownerUuid = new UUID(0L, 0L);
        }
        this.getEntityData().set(DATA_OWNER_NAME, this.ownerName);
        this.getEntityData().set(DATA_OWNER_UUID, this.ownerUuid.toString());
        this.expireAt = input.getLongOr("ExpireAt", 0L);
        this.storedXp = input.getIntOr("Xp", 0);
        int i = 0;
        for (ItemStack stack : input.listOrEmpty("Items", ItemStack.OPTIONAL_CODEC)) {
            if (i >= SLOTS) break;
            this.items.set(i++, stack);
        }
    }

    @Override
    protected void addAdditionalSaveData(ValueOutput output) {
        output.putString("OwnerName", this.ownerName);
        output.putString("OwnerUuid", this.ownerUuid.toString());
        output.putLong("ExpireAt", this.expireAt);
        output.putInt("Xp", this.storedXp);
        ValueOutput.TypedOutputList<ItemStack> list = output.list("Items", ItemStack.OPTIONAL_CODEC);
        for (ItemStack stack : this.items) {
            list.add(stack);
        }
    }

    @Override
    public void tick() {
        super.tick();
        if (!(this.level() instanceof ServerLevel server)) return;
        if (this.expireAt > 0 && server.getGameTime() >= this.expireAt) {
            this.expire();
            return;
        }
        // 取空之后把经验还给站在尸体旁边的玩家，避免经验凭空留在空尸体里
        if (this.storedXp > 0 && this.isAllEmpty()) {
            Player nearby = server.getNearestPlayer(this, 8.0D);
            if (nearby != null) {
                nearby.giveExperiencePoints(this.storedXp);
                this.storedXp = 0;
            }
        }
    }

    /** 容器改格子后调用；尸体不分客户端/服务端，这里只是给原版菜单一个空实现。 */
    public void setChanged() {
    }

    public boolean isAllEmpty() {
        for (ItemStack stack : this.items) {
            if (!stack.isEmpty()) return false;
        }
        return true;
    }

    private void expire() {
        double x = this.getX();
        double y = this.getY() + 0.2D;
        double z = this.getZ();
        for (ItemStack stack : this.items) {
            if (stack.isEmpty()) continue;
            ItemEntity drop = new ItemEntity(this.level(), x, y, z, stack.copy());
            drop.setDefaultPickUpDelay();
            this.level().addFreshEntity(drop);
        }
        this.items.clear();
        if (this.storedXp > 0) {
            this.level().addFreshEntity(new ExperienceOrb(this.level(), x, y, z, this.storedXp));
            this.storedXp = 0;
        }
        this.discard();
    }

    @Override
    public InteractionResult interact(Player player, InteractionHand hand, Vec3 hit) {
        if (!player.level().isClientSide()) {
            this.openCorpse(player);
        }
        return InteractionResult.SUCCESS;
    }

    public void openCorpse(Player player) {
        CorpseContainer container = new CorpseContainer(this);
        String title = this.displayOwner().isEmpty() ? "遗体" : this.displayOwner() + " 的遗体";
        player.openMenu(new net.minecraft.world.SimpleMenuProvider(
                (id, inv, p) -> new net.minecraft.world.inventory.ChestMenu(
                        net.minecraft.world.inventory.MenuType.GENERIC_9x6, id, inv, container, 6),
                net.minecraft.network.chat.Component.literal(title)));
    }

    @Override
    public boolean hurtServer(ServerLevel level, net.minecraft.world.damagesource.DamageSource source, float amount) {
        return false; // 尸体不会被打坏
    }

    @Override
    public boolean isPickable() {
        return true;
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public boolean isAttackable() {
        return false;
    }

    /** 把尸体里的物品当作一个只读外观的 54 格容器，菜单里的点选/Shift 点击全部走原版逻辑。 */
    public static final class CorpseContainer implements Container {
        private final CorpseEntity corpse;

        public CorpseContainer(CorpseEntity corpse) {
            this.corpse = corpse;
        }

        @Override
        public int getContainerSize() {
            return SLOTS;
        }

        @Override
        public boolean isEmpty() {
            return corpse.isAllEmpty();
        }

        @Override
        public ItemStack getItem(int slot) {
            return slot >= 0 && slot < SLOTS ? corpse.items.get(slot) : ItemStack.EMPTY;
        }

        @Override
        public ItemStack removeItem(int slot, int amount) {
            ItemStack stack = getItem(slot);
            if (stack.isEmpty() || amount <= 0) return ItemStack.EMPTY;
            ItemStack split = stack.split(amount);
            if (!split.isEmpty()) corpse.setChanged();
            return split;
        }

        @Override
        public ItemStack removeItemNoUpdate(int slot) {
            ItemStack stack = getItem(slot);
            if (stack.isEmpty()) return ItemStack.EMPTY;
            corpse.items.set(slot, ItemStack.EMPTY);
            return stack;
        }

        @Override
        public void setItem(int slot, ItemStack stack) {
            if (slot < 0 || slot >= SLOTS) return;
            corpse.items.set(slot, stack);
            corpse.setChanged();
        }

        @Override
        public void setChanged() {
            corpse.setChanged();
        }

        @Override
        public boolean stillValid(Player player) {
            return !corpse.isRemoved() && player.distanceToSqr(corpse) <= 64.0D;
        }

        @Override
        public void clearContent() {
            corpse.items.clear();
            corpse.setChanged();
        }
    }
}
