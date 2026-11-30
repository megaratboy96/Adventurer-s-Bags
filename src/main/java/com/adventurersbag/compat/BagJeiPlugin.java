package com.adventurersbag.compat;

import com.adventurersbag.client.BagCraftingScreen;
import com.adventurersbag.client.BagRecyclingScreen;
import com.adventurersbag.client.BagScreen;
import com.adventurersbag.crafting.*;
import com.adventurersbag.menu.*;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.constants.RecipeTypes;
import mezz.jei.api.gui.handlers.IGuiContainerHandler;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.Rect2i;
import java.util.List;
import mezz.jei.api.recipe.transfer.*;
import mezz.jei.api.registration.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.crafting.*;
import net.neoforged.neoforge.network.PacketDistributor;
import java.util.Optional;

/** Optional JEI discovery only: neither JEI nor Sophisticated Backpacks is a runtime dependency. */
@JeiPlugin
public final class BagJeiPlugin implements IModPlugin {
    public ResourceLocation getPluginUid(){return ResourceLocation.fromNamespaceAndPath("adventurersbag","crafting");}
    @Override public void registerRecipeTransferHandlers(IRecipeTransferRegistration registration){
        registration.addRecipeTransferHandler(new Transfer<>(BagCraftingMenu.class,AdventurersBagMenus.CRAFTING.get(),registration.getTransferHelper()),RecipeTypes.CRAFTING);
        registration.addRecipeTransferHandler(new Transfer<>(ReadOnlyBagMenu.class,AdventurersBagMenus.BAG.get(),registration.getTransferHelper()),RecipeTypes.CRAFTING);
    }
    @Override public void registerRecipeCatalysts(IRecipeCatalystRegistration registration){
        registration.addRecipeCatalyst(new net.minecraft.world.item.ItemStack(com.adventurersbag.item.AdventurersBagItems.ADVENTURERS_BAG.get()),RecipeTypes.CRAFTING);
    }
    @Override public void registerGuiHandlers(IGuiHandlerRegistration registration){
        registration.addGuiContainerHandler(BagScreen.class, new IGuiContainerHandler<BagScreen>() {
            @Override public List<Rect2i> getGuiExtraAreas(BagScreen screen) {
                return List.of(BagScreen.navigationTabBounds(screen));
            }
        });
        registration.addGuiContainerHandler(BagCraftingScreen.class, new WorkbenchPanel<>());
        registration.addGuiContainerHandler(BagRecyclingScreen.class, new WorkbenchPanel<>());
        registration.addRecipeClickArea(BagCraftingScreen.class,232,108,10,4,RecipeTypes.CRAFTING);
    }

    private static final class WorkbenchPanel<T extends AbstractContainerScreen<?>> implements IGuiContainerHandler<T> {
        @Override public List<Rect2i> getGuiExtraAreas(T screen) {
            return List.of(BagScreen.navigationTabBounds(screen), BagScreen.workbenchPanelBounds(screen));
        }
    }
    private record Transfer<C extends AbstractContainerMenu>(Class<C> containerClass,MenuType<C> menuType,IRecipeTransferHandlerHelper helper) implements IRecipeTransferHandler<C,RecipeHolder<CraftingRecipe>> {
        public Class<? extends C> getContainerClass(){return containerClass;}
        public Optional<MenuType<C>> getMenuType(){return Optional.of(menuType);}
        public mezz.jei.api.recipe.RecipeType<RecipeHolder<CraftingRecipe>> getRecipeType(){return RecipeTypes.CRAFTING;}
        public IRecipeTransferError transferRecipe(C menu,RecipeHolder<CraftingRecipe> recipe,IRecipeSlotsView slots,Player player,boolean maximum,boolean doTransfer){
            if(!menu.getCarried().isEmpty())return helper.createUserErrorWithTooltip(net.minecraft.network.chat.Component.literal("Put down the held item before transferring a recipe."));
            // Only the recipe ID is a request. The server resolves ingredients and checks the complete bag.
            if (doTransfer) {
                // JEI restores its parent screen after the transfer handler returns.
                net.minecraft.client.Minecraft.getInstance().tell(() -> {
                    if (player.containerMenu == menu)
                        PacketDistributor.sendToServer(new CraftingPackets.Request(menu.containerId, 1, recipe.id().toString(), maximum));
                });
            }
            return null;
        }
    }
}
