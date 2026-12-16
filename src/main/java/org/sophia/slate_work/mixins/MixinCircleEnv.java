package org.sophia.slate_work.mixins;

import at.petrak.hexcasting.api.HexAPI;
import at.petrak.hexcasting.api.addldata.ADMediaHolder;
import at.petrak.hexcasting.api.casting.circles.BlockEntityAbstractImpetus;
import at.petrak.hexcasting.api.casting.circles.CircleExecutionState;
import at.petrak.hexcasting.api.casting.eval.CastingEnvironment;
import at.petrak.hexcasting.api.casting.eval.env.CircleCastEnv;
import at.petrak.hexcasting.api.casting.eval.sideeffects.EvalSound;
import at.petrak.hexcasting.api.utils.MediaHelper;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtHelper;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import org.jetbrains.annotations.Nullable;
import org.sophia.slate_work.blocks.entities.HotbarLociEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

@Mixin(CircleCastEnv.class)
public abstract class MixinCircleEnv extends CastingEnvironment {
    public MixinCircleEnv(ServerWorld world) {
        super(world);
    }

    @Shadow public abstract CircleExecutionState circleState();

    @Shadow @Final protected CircleExecutionState execState;

    @Shadow public abstract @Nullable BlockEntityAbstractImpetus getImpetus();

    @Shadow
    public abstract long extractMediaEnvironment(long cost, boolean simulate);

    @WrapOperation(method = "postExecution(Lat/petrak/hexcasting/api/casting/eval/CastResult;)V",
            at = @At(value = "INVOKE",
                    target = "Lat/petrak/hexcasting/api/casting/eval/sideeffects/EvalSound;sound()Lnet/minecraft/sound/SoundEvent;"
            )
    )
    public SoundEvent slate_work$shushYouToo(EvalSound instance, Operation<SoundEvent> original){
        var image = this.circleState().currentImage;
        var volume = image.getUserData().getFloat("volume");
        var mute = image.getUserData().getBoolean("mute");
        if (mute && this.getImpetus() != null && volume != 0 && instance.sound() != null){
            if (this.getImpetus().getWorld() != null) {
                BlockPos soundPos = this.execState.currentPos;
                this.getImpetus().getWorld().playSound(null, soundPos, instance.sound(), SoundCategory.PLAYERS, volume, 1.0F);
            }
        }
        return null;
    }

    @Inject(method = "getUsableStacks", at = @At("RETURN"), cancellable = true, remap = false)
    private void slate_work$getUsableStacks(CastingEnvironment.StackDiscoveryMode mode, CallbackInfoReturnable<List<ItemStack>> cir){
        var data = this.execState.currentImage.getUserData();
        if (world.getBlockEntity(NbtHelper.toBlockPos(data.getCompound("hotbar_loci"))) instanceof HotbarLociEntity entity){
            //var list = cir.getReturnValue();
            var list = new ArrayList<>(entity.getStacksSorted());
            list.addAll(cir.getReturnValue());
            cir.setReturnValue(list);
            cir.cancel();
        }
    }

    @Inject(method = "getPrimaryStacks", at = @At("RETURN"), cancellable = true, remap = false)
    private void slate_work$gePrimaryStacks(CallbackInfoReturnable<List<HeldItemInfo>> cir){
        var data = this.execState.currentImage.getUserData();
        if (world.getBlockEntity(NbtHelper.toBlockPos(data.getCompound("hotbar_loci"))) instanceof HotbarLociEntity entity){
            var list = new ArrayList<HeldItemInfo>(); //makes it Mutable
            list.add(0, new HeldItemInfo(entity.getCurrentSlot(), Hand.OFF_HAND));
            list.addAll(cir.getReturnValue());
            cir.setReturnValue(list);
            cir.cancel();
        }
    }

    @Inject(method = "replaceItem", at = @At("HEAD"), cancellable = true)
    private void slate_work$replaceItem(Predicate<ItemStack> stackOk, ItemStack replaceWith, @Nullable Hand hand, CallbackInfoReturnable<Boolean> cir){
        var data = this.execState.currentImage.getUserData();
        if (world.getBlockEntity(NbtHelper.toBlockPos(data.getCompound("hotbar_loci"))) instanceof HotbarLociEntity entity){
            int slot = 0;
            for (ItemStack stack: entity.getStacks()){
                if (stackOk.test(stack)){
                    entity.setStack(slot, replaceWith);
                    entity.sync();
                    cir.setReturnValue(true);
                    cir.cancel();
                    return;
                }
                slot++;
            }
        }
    }

    @Inject(method = "extractMediaEnvironment", at = @At(value = "HEAD", target = "Lat/petrak/hexcasting/api/casting/circles/BlockEntityAbstractImpetus;setMedia(J)V"), cancellable = true, remap = false)
    private void slate_work$extractMedia(long cost, boolean simulate, CallbackInfoReturnable<Long> cir){
        var data = this.execState.currentImage.getUserData();
        long time = this.world.getTime();

        // Hack! We do this so we know we have already extracted Media. This is done
        // so we don't infinitely call ourselves, but still use the original logic (IE: for other mixins)
        boolean hasChecked = (
                (!simulate && data.contains("already_extracted_media")
                        && data.getLong("already_extracted_media") == time)
                || (simulate && data.contains("already_extracted_simualted")
                        && data.getLong("already_extracted_simualted") == time));

        if (cost != 0
                && !hasChecked
                && world.getBlockEntity(NbtHelper.toBlockPos(data.getCompound("hotbar_loci"))) instanceof HotbarLociEntity entity){
            var media = cost;

            ArrayList<ADMediaHolder> sources = new ArrayList<>();
            for (ItemStack item : entity.getStacksSorted()) {
                var holder = HexAPI.instance().findMediaHolder(item);
                if (holder != null && holder.canProvide()) sources.add(holder);
            }
            sources.sort(MediaHelper::compareMediaItem);

            for (var source : sources) {
                var found = MediaHelper.extractMedia(source, media, false, simulate);
                media -= found;
                if (media <= 0) {
                    media = 0L; // Oops.
                    break;
                }
            }
            if (simulate){
                data.putLong("already_extracted_simualted", time);
            } else {
                data.putLong("already_extracted_media", time);
            }

            cir.setReturnValue(this.extractMediaEnvironment(media, simulate));
        }
    }
}