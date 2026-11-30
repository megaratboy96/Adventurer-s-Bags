package com.adventurersbag.crafting;

import com.adventurersbag.data.BagWorldDataManager;
import com.adventurersbag.compat.MeNetwork;
import com.adventurersbag.compat.MePackets;
import com.adventurersbag.compat.MeService;
import com.adventurersbag.compat.MeTransfer;
import com.adventurersbag.item.BagItem;
import net.minecraft.core.NonNullList;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.*;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.*;
import java.util.*;

/** Base crafting feature. Real input slots persist; outputs only come from current server recipes. */
public final class BagCraftingMenu extends AbstractContainerMenu {
    public static final int BAG_SLOT_START=46,BAG_SLOT_END=100,SCROLL_UP=80,SCROLL_DOWN=81,SCROLL_TO=100;
    private final com.adventurersbag.menu.ReadOnlyBagPage bagPage;
    private final com.adventurersbag.menu.ExpandedSlotCounts expandedCounts = new com.adventurersbag.menu.ExpandedSlotCounts();
    private int firstRow,maxRow,bagRefresh,meAvailable,networkMode;

    public com.adventurersbag.compat.MeTerminalView networkView() {
        return bagPage == null ? null : bagPage.network();
    }

    public boolean isMeView() { return networkMode != 0; }

    public int expandedStoredCount(int menuSlot) {
        return menuSlot >= BAG_SLOT_START && menuSlot < BAG_SLOT_END
                ? expandedCounts.get(bagPage, menuSlot - BAG_SLOT_START) : 0;
    }
    public int firstRow(){return firstRow;}public int maxRow(){return maxRow;}
    public static final int OUTPUT_TARGET=0,REFILL=1,CLEAR=3,STOCK=4,PREVIOUS=5,NEXT=6;
    private boolean recoveryAvailable;
    public boolean hasRecoveredItems(){return recoveryAvailable;}
    public boolean hasMeLink() { return meAvailable != 0; }

    private final com.adventurersbag.menu.BagQuickCraft quickCraft = new com.adventurersbag.menu.BagQuickCraft();
    private final Player player;
    private final UUID bag;
    private final BagCraftingData storage;
    private final BagCraftingData.State state;
    private final CraftingContainer grid;
    private final ResultContainer result=new ResultContainer();
    private final ResultSlot resultSlot;
    private int suppress=1,flags,selected,recipeCount;
    private List<RecipeHolder<CraftingRecipe>> recipes=List.of();
    private RecipeHolder<CraftingRecipe> chosen;
    public BagCraftingMenu(int id,Inventory inventory){this(id,inventory,null);}
    public BagCraftingMenu(int id,Inventory inventory,UUID bag){
        this(id, inventory, bag, null, 0);
    }

    public BagCraftingMenu(int id, Inventory inventory, UUID bag, com.adventurersbag.compat.MeTerminalView networkView, int startingRow) {
        super(com.adventurersbag.menu.AdventurersBagMenus.CRAFTING.get(),id);
        player=inventory.player;this.bag=bag;
        storage=player instanceof ServerPlayer server&&bag!=null?BagCraftingData.get(server.getServer()):null;
        state=storage==null?new BagCraftingData.State():storage.state(bag);
        bagPage=storage==null?null:new com.adventurersbag.menu.ReadOnlyBagPage(BagWorldDataManager.get(),bag,player.getUUID(),0,com.adventurersbag.data.BagExtrasData.forServer(((ServerPlayer)player).getServer()));
        if (networkView != null && bagPage != null && player instanceof ServerPlayer server && MeService.hasRoom(server, bag)) {
            networkMode = 1;
            bagPage.setNetworkMode(networkView);
            firstRow = Math.max(0, Math.min(startingRow, bagPage.getMaxFirstRow()));
            bagPage.setFirstRow(firstRow);
        }
        Container bagView=bagPage==null?new net.minecraft.world.SimpleContainer(54):bagPage;
        maxRow=bagPage==null?10:bagPage.getMaxFirstRow();
        grid=new TransientCraftingContainer(this,3,3){@Override public void setChanged(){BagCraftingMenu.this.slotsChanged(this);}};
        resultSlot=new ResultSlot(player,grid,result,0,229,116){
            @Override public void onTake(Player player,ItemStack stack){checkTakeAchievements(stack);consumeRecipe();}
        };
        addSlot(resultSlot);
        for(int i=0;i<9;i++)addSlot(new Slot(grid,i,211+(i%3)*18,53+(i/3)*18){
            @Override public boolean mayPlace(ItemStack stack){return !(stack.getItem() instanceof BagItem);}
        });
        for(int row=0;row<3;row++)for(int col=0;col<9;col++)addSlot(new Slot(inventory,col+row*9+9,8+col*18,140+row*18));
        for(int col=0;col<9;col++)addSlot(new Slot(inventory,col,8+col*18,198));
        for(int i=0;i<54;i++)addSlot(new Slot(bagView,i,8+(i%9)*18,18+(i/9)*18){
            @Override public boolean mayPlace(ItemStack stack){return bagPage == null ? !(stack.getItem() instanceof BagItem) : bagPage.canPlaceItem(getSlotIndex(), stack);}
        });
        addDataSlot(new DataSlot(){public int get(){return firstRow;}public void set(int value){firstRow=value;}});
        addDataSlot(new DataSlot(){public int get(){return maxRow;}public void set(int value){maxRow=value;}});
        addDataSlot(new DataSlot(){public int get(){return flags;}public void set(int value){flags=value;}});
        addDataSlot(new DataSlot(){public int get(){return selected;}public void set(int value){selected=value;}});
        addDataSlot(new DataSlot(){public int get(){return recipeCount;}public void set(int value){recipeCount=value;}});
        addDataSlot(new DataSlot() {
            @Override public int get() { return meAvailable; }
            @Override public void set(int value) { meAvailable = value; }
        });
        if (player instanceof ServerPlayer server && bag != null
                && com.adventurersbag.compat.MeService.hasRoom(server, bag)) meAvailable = 1;
        addDataSlot(new DataSlot() {
            @Override public int get() { return networkMode; }
            @Override public void set(int value) { networkMode = value; }
        });
        addDataSlot(new DataSlot(){
            public int get(){return bagPage==null?(recoveryAvailable?1:0):(bagPage.hasRecoveredItems()?1:0);}
            public void set(int value){recoveryAvailable=value!=0;}
        });
        expandedCounts.register(bagPage, this::addDataSlot);
        for(int i=0;i<9;i++)grid.setItem(i,state.grid[i].copy());
        suppress=0;save(false);updateResult();
    }
    public UUID bagId(){return bag;}
    public boolean refill(){return (flags&1)!=0;}
    public boolean outputToStorage(){return (flags&4)!=0;}
    public int selected(){return selected;}
    public int recipeCount(){return recipeCount;}
    private ItemStack[] gridCopy(){var items=new ItemStack[9];for(int i=0;i<9;i++)items[i]=grid.getItem(i).copy();return items;}
    private ItemStack[] playerCopy(){var items=new ItemStack[36];for(int i=0;i<36;i++)items[i]=player.getInventory().getItem(i).copy();return items;}
    private boolean unchangedPlayer(ItemStack[] before){for(int i=0;i<36;i++)if(!ItemStack.matches(before[i],player.getInventory().getItem(i)))return false;return true;}
    private void setPlayer(ItemStack[] after){for(int i=0;i<36;i++)player.getInventory().setItem(i,after[i]);player.getInventory().setChanged();}
    private void save(boolean remember){
        if(storage==null)return;
        for(int i=0;i<9;i++){state.grid[i]=grid.getItem(i).copy();if(remember)state.pattern[i]=grid.getItem(i).isEmpty()?ItemStack.EMPTY:grid.getItem(i).copy();}
        boolean outputToStorage = isMeView() ? state.outputToMe : state.outputToBag;
        flags=(state.refill?1:0)|(outputToStorage?4:0);storage.setDirty();
    }
    @Override public void slotsChanged(Container container){if(suppress==0&&!player.level().isClientSide()){save(true);updateResult();}}
    private void updateResult(){
        if(player.level().isClientSide()||suppress>0)return;
        var previous=chosen==null?null:chosen.id();
        recipes=player.level().getRecipeManager().getRecipesFor(RecipeType.CRAFTING,grid.asCraftInput(),player.level()).stream().sorted(Comparator.comparing(r->r.id().toString())).toList();
        recipeCount=recipes.size();selected=Math.max(0,Math.min(selected,Math.max(0,recipeCount-1)));
        if(previous!=null)for(int i=0;i<recipes.size();i++)if(recipes.get(i).id().equals(previous))selected=i;
        chosen=recipes.isEmpty()?null:recipes.get(selected);
        ItemStack output=ItemStack.EMPTY;
        if(chosen!=null&&result.setRecipeUsed(player.level(),(ServerPlayer)player,chosen)){
            var candidate=chosen.value().assemble(grid.asCraftInput(),player.level().registryAccess());
            if(candidate.isItemEnabled(player.level().enabledFeatures()))output=candidate;
        }
        result.setItem(0,output);refreshBag();broadcastChanges();
    }
    private void consumeRecipe(){
        if(chosen==null)return;
        var input=grid.asPositionedCraftInput();NonNullList<ItemStack> leftovers;
        net.neoforged.neoforge.common.CommonHooks.setCraftingPlayer(player);
        try{leftovers=chosen.value().getRemainingItems(input.input());}finally{net.neoforged.neoforge.common.CommonHooks.setCraftingPlayer(null);}
        suppress++;
        try{
            for(int row=0;row<input.input().height();row++)for(int col=0;col<input.input().width();col++){
                int index=col+input.left()+(row+input.top())*3;
                if(!grid.getItem(index).isEmpty())grid.removeItem(index,1);
                int remainingIndex=col+row*input.input().width();
                var remainder=remainingIndex<leftovers.size()?leftovers.get(remainingIndex).copy():ItemStack.EMPTY;
                if(remainder.isEmpty())continue;
                var current=grid.getItem(index);
                if(current.isEmpty()&&remainder.getCount()<=remainder.getMaxStackSize())grid.setItem(index,remainder);
                else if(ItemStack.isSameItemSameComponents(current,remainder)&&current.getCount()+remainder.getCount()<=current.getMaxStackSize())grid.setItem(index,current.copyWithCount(current.getCount()+remainder.getCount()));
                else returnRemainder(remainder, ingredientNetwork());
            }
            if(state.refill)stockInternal();
        }finally{suppress--;}
        save(false);updateResult();
    }
    private void returnRemainder(ItemStack stack, MeNetwork network){
        var left = isMeView()
                ? stack.copyWithCount(stack.getCount() - insertIntoMe(stack, network))
                : BagWorldDataManager.get().insert(bag, stack);
        if(!left.isEmpty()&&!player.getInventory().add(left))player.drop(left,false);
    }
    private void status(String message){if(player instanceof ServerPlayer server)CraftingPackets.status(server,message);}
    private boolean commit(com.adventurersbag.inventory.LogicalInventory before,ItemStack[] beforePlayer,CraftingPlan.Plan plan,boolean remember){
        return commit(before, beforePlayer, plan, remember, null);
    }

    private boolean commit(com.adventurersbag.inventory.LogicalInventory before, ItemStack[] beforePlayer,
                           CraftingPlan.Plan plan, boolean remember, MeNetwork network) {
        if (plan == null || !unchangedPlayer(beforePlayer)) return false;
        List<ItemStack> extracted = new ArrayList<>();
        for (ItemStack required : plan.networkItems()) {
            if (network == null) return false;
            ItemStack taken = network.extract(required, required.getCount());
            if (!taken.isEmpty()) extracted.add(taken);
            if (!ItemStack.matches(required, taken)) {
                returnNetworkItems(network, extracted);
                return false;
            }
        }
        if (!BagWorldDataManager.get().commitCrafting(bag,before,plan.bag())) {
            returnNetworkItems(network, extracted);
            return false;
        }
        suppress++;try{setPlayer(plan.player());for(int i=0;i<9;i++)grid.setItem(i,plan.grid()[i]);}finally{suppress--;}
        save(remember);return true;
    }
    private void returnNetworkItems(MeNetwork network, List<ItemStack> extracted) {
        for (ItemStack stack : extracted) {
            int returned = network.insert(stack, false);
            if (returned < stack.getCount()) {
                var left = stack.copyWithCount(stack.getCount() - returned);
                if (!player.getInventory().add(left)) player.drop(left, false);
            }
        }
    }

    private MeNetwork ingredientNetwork() {
        return isMeView() && player instanceof ServerPlayer server ? MeService.linkedNetwork(server, bag) : null;
    }

    private int insertIntoMe(ItemStack stack, MeNetwork network) {
        return network == null || stack.isEmpty() ? 0
                : MeTransfer.accepted(stack.getCount(), network.insert(stack.copy(), false));
    }

    private boolean clearGridToMe(MeNetwork network) {
        boolean empty = true;
        suppress++;
        try {
            for (int i = 0; i < grid.getContainerSize(); i++) {
                var stack = grid.getItem(i);
                int moved = insertIntoMe(stack, network);
                if (moved > 0) grid.setItem(i, stack.copyWithCount(stack.getCount() - moved));
                empty &= grid.getItem(i).isEmpty();
            }
        } finally {
            suppress--;
            save(true);
            updateResult();
        }
        return empty;
    }

    private boolean stockInternal(){
        var before=BagWorldDataManager.get().craftingSnapshot(bag);var inventory=playerCopy();
        if (before == null) return false;
        MeNetwork network = ingredientNetwork();
        var plan = CraftingPlan.restock(before, inventory, gridCopy(), state.pattern,
                network == null ? List.of() : network.countsFor(state.pattern), isMeView());
        return commit(before, inventory, plan, false, network);
    }
    public boolean fillRecipe(ResourceLocation id,boolean maximum){
        if(!stillValid(player)||!getCarried().isEmpty())return false;
        var entry=player.level().getRecipeManager().byKey(id).orElse(null);
        if(entry==null||!(entry.value() instanceof CraftingRecipe recipe)){status("This is not a crafting-table recipe.");return false;}
        var ingredients=new Ingredient[9];Arrays.fill(ingredients,Ingredient.EMPTY);
        var list=recipe.getIngredients();
        if(recipe instanceof ShapedRecipe shaped){
            if(shaped.getWidth()>3||shaped.getHeight()>3)return false;
            for(int y=0;y<shaped.getHeight();y++)for(int x=0;x<shaped.getWidth();x++)ingredients[x+y*3]=list.get(x+y*shaped.getWidth());
        }else{if(list.size()>9||list.isEmpty()){status("Place inputs manually for this special recipe.");return false;}for(int i=0;i<list.size();i++)ingredients[i]=list.get(i);}
        var before=BagWorldDataManager.get().craftingSnapshot(bag);if(before==null)return false;var inventory=playerCopy();
        MeNetwork network = ingredientNetwork();
        if (isMeView()) {
            if (network == null) { status("ME network unavailable."); return false; }
            if (!clearGridToMe(network)) { status("The ME network could not accept the previous ingredients. Remaining items are in the grid."); return false; }
        }
        var previousGrid = gridCopy();
        var networkContents = network == null ? List.<MeNetwork.Entry>of() : network.contents();
        var cleared = Arrays.stream(previousGrid).allMatch(ItemStack::isEmpty)
                ? null : CraftingPlan.clear(before, inventory, previousGrid);
        // If storage is full, the new recipe can still reuse ingredients or free a slot.
        var plan = cleared == null
                ? CraftingPlan.recipe(before, inventory, previousGrid, ingredients, maximum, networkContents, isMeView())
                : CraftingPlan.recipe(cleared.bag(), cleared.player(), cleared.grid(), ingredients, maximum, networkContents);
        if (plan == null || !recipe.matches(CraftingInput.of(3, 3, Arrays.asList(plan.grid())), player.level())) {
            if (cleared == null) {
                status("Could not load the recipe. Check its ingredients and make room for the previous grid.");
                return false;
            }
            if (!commit(before, inventory, cleared, true)) {
                status("Could not load the recipe or return the previous ingredients. The grid was kept.");
                return false;
            }
            updateResult();
            status("Previous ingredients returned to storage. Check the ingredients for the new recipe.");
            return false;
        }
        if(!commit(before,inventory,plan,true,network)){status("Inventory changed; try the recipe again.");return false;}
        chosen=null;updateResult();for(int i=0;i<recipes.size();i++)if(recipes.get(i).id().equals(id)){selected=i;chosen=recipes.get(i);break;}
        updateResult();status(isMeView() ? "Recipe loaded from ME storage." : "Recipe loaded from bag first, then player inventory.");return true;
    }
    private boolean craftOne(boolean quick){
        if(chosen==null||!chosen.value().matches(grid.asCraftInput(),player.level()))return false;
        var live=player.level().getRecipeManager().byKey(chosen.id()).orElse(null);
        if(live==null||live.value()!=chosen.value()){chosen=null;updateResult();return false;}
        var assembled=chosen.value().assemble(grid.asCraftInput(),player.level().registryAccess());
        if(!ItemStack.matches(assembled,result.getItem(0))){updateResult();return false;}
        if(!result.setRecipeUsed(player.level(),(ServerPlayer)player,chosen))return false;
        var output=result.getItem(0).copy();if(output.isEmpty())return false;
        if(quick){
            if (isMeView() && state.outputToMe) {
                var network = ingredientNetwork();
                if (network == null) { status("ME network unavailable."); return false; }
                if (network.insert(output.copy(), true) < output.getCount()) {
                    status("ME network cannot accept the crafted stack.");
                    return false;
                }
                int inserted = MeTransfer.accepted(output.getCount(), network.insert(output.copy(), false));
                if (inserted == 0) { status("ME network cannot accept the crafted stack."); return false; }
                // If capacity changes after simulation, finish exactly one craft
                // and keep the uninserted part on the cursor.
                if (inserted < output.getCount()) setCarried(output.copyWithCount(output.getCount() - inserted));
            } else if (!isMeView() && state.outputToBag) {
                var before=BagWorldDataManager.get().craftingSnapshot(bag);if(before==null)return false;var after=before.copy();
                if(!after.insert(output).isEmpty()||!BagWorldDataManager.get().commitCrafting(bag,before,after))return false;
            }else{
                var before=playerCopy();var after=CraftingPlan.copies(before);if(!CraftingPlan.insertPlayer(after,output).isEmpty()||!unchangedPlayer(before))return false;setPlayer(after);
            }
        }else{
            var held=getCarried();if(!held.isEmpty()&&!ItemStack.isSameItemSameComponents(held,output))return false;
            if(held.getCount()+output.getCount()>output.getMaxStackSize())return false;
            setCarried(output.copyWithCount(held.getCount()+output.getCount()));
        }
        var taken=resultSlot.remove(output.getCount());resultSlot.onTake(player,taken);return true;
    }
    @Override public void clicked(int slot,int button,ClickType type,Player player){
        if (player.level().isClientSide()) {
            if (type == ClickType.QUICK_CRAFT) { super.clicked(slot, button, type, player); return; }
            if (isMeView() && slot >= BAG_SLOT_START && slot < BAG_SLOT_END) {
                if (type == ClickType.PICKUP && getCarried().isEmpty()) {
                    var preview = getSlot(slot).getItem();
                    if (!preview.isEmpty()) setCarried(preview.copyWithCount(button == 1 ? (preview.getCount() + 1) / 2 : preview.getCount()));
                }
            } else if (isMeView() && slot != 0) super.clicked(slot, button, type, player);
            return;
        }
        if(!stillValid(player))return;
        if (type == ClickType.QUICK_CRAFT) {
            quickCraft.handle(this, bagPage, player, slot, button, BAG_SLOT_START);
            save(false);
            refreshBag();
            broadcastFullState();
            return;
        }
        quickCraft.reset();
        if(slot>=BAG_SLOT_START&&slot<BAG_SLOT_END){
            int display=slot-BAG_SLOT_START;
            if(type==ClickType.PICKUP&&(button==0||button==1)){
                var held=getCarried();
                if(held.isEmpty()){var preview=bagPage.getItem(display);setCarried(bagPage.withdraw(player,display,button==1?(preview.getCount()+1)/2:preview.getMaxStackSize()));}
                else if(bagPage.canPlaceItem(display, held)){
                    var existing=bagPage.getItem(display);
                    if(isMeView() || existing.isEmpty()||ItemStack.isSameItemSameComponents(existing,held)){
                        var offered=held.copyWithCount(button==1?1:held.getCount());var left=bagPage.deposit(player,display,offered);var remaining=held.copy();remaining.shrink(offered.getCount()-left.getCount());setCarried(remaining);
                    } else if (button == 0) {
                        var swapped = com.adventurersbag.menu.FilteredBagSwap.exchange(bagPage.getDatabase(), bag,
                                bagPage.logicalSlot(display), held, bagPage::matchesSearch);
                        if (swapped != null) setCarried(swapped);
                    }
                }
            }else if(type==ClickType.QUICK_MOVE)quickMoveStack(player,slot);
            refreshBag();
            if (isMeView() && player instanceof ServerPlayer server) MePackets.sendState(server, this, bagPage);
            broadcastFullState();
            return;
        }
        if(slot==0){
            if(type==ClickType.PICKUP&&(button==0||button==1))craftOne(false);
            else if(type==ClickType.QUICK_MOVE&&getCarried().isEmpty()){
                var recipe=chosen==null?null:chosen.id();var output=result.getItem(0).copy();
                for(int i=0;i<64&&getCarried().isEmpty()&&chosen!=null&&chosen.id().equals(recipe)&&ItemStack.isSameItemSameComponents(output,result.getItem(0));i++)if(!craftOne(true))break;
                if (isMeView() && player instanceof ServerPlayer server) {
                    bagPage.network().refresh();
                    refreshBag();
                    syncNetworkView(server);
                }
            }
            broadcastFullState();return;
        }
        super.clicked(slot,button,type,player);save(false);refreshBag();broadcastChanges();
    }
    @Override public boolean canDragTo(Slot slot) {
        return (!isMeView() || slot.index < BAG_SLOT_START || slot.index >= BAG_SLOT_START + 54) && super.canDragTo(slot);
    }
    @Override public boolean canTakeItemForPickAll(ItemStack stack,Slot slot){return slot.container!=result&&slot.index<BAG_SLOT_START&&super.canTakeItemForPickAll(stack,slot);}
    @Override public ItemStack quickMoveStack(Player player,int index){
        if(index<=0||index>=slots.size()||!stillValid(player))return ItemStack.EMPTY;
        if(index>=BAG_SLOT_START){
            if(!getCarried().isEmpty())return ItemStack.EMPTY;
            int display=index-BAG_SLOT_START,logical=bagPage.logicalSlot(display);if(logical<0)return ItemStack.EMPTY;
            var stack=bagPage.getItem(display).copy();if(stack.isEmpty())return ItemStack.EMPTY;
            if (isMeView()) {
                int available = stack.getCount() - CraftingPlan.insertPlayer(playerCopy(), stack).getCount();
                if (available > 0) {
                    ItemStack extracted = bagPage.withdraw(player, display, available);
                    var inventory = playerCopy();
                    CraftingPlan.insertPlayer(inventory, extracted);
                    setPlayer(inventory);
                }
                return ItemStack.EMPTY;
            }
            var before=BagWorldDataManager.get().craftingSnapshot(bag);if(before==null)return ItemStack.EMPTY;var candidate=before.copy();
            var oldPlayer=playerCopy();var afterPlayer=CraftingPlan.copies(oldPlayer);var left=CraftingPlan.insertPlayer(afterPlayer,stack);int accepted=stack.getCount()-left.getCount();if(accepted<=0)return ItemStack.EMPTY;
            candidate.extract(logical,accepted);
            if(unchangedPlayer(oldPlayer)&&BagWorldDataManager.get().commitCrafting(bag,before,candidate)){setPlayer(afterPlayer);refreshBag();broadcastChanges();}
            return ItemStack.EMPTY;
        }
        var slot=slots.get(index);var original=slot.getItem().copy();if(original.isEmpty())return ItemStack.EMPTY;var moving=original.copy();
        if (index < 10 && isMeView())
            moving = moving.copyWithCount(moving.getCount() - insertIntoMe(moving, ingredientNetwork()));
        else if(index<10)moving=BagWorldDataManager.get().insert(bag,moving);
        else {if(moving.getItem() instanceof BagItem)return ItemStack.EMPTY;moveItemStackTo(moving,1,10,false);}
        if(moving.getCount()==original.getCount())return ItemStack.EMPTY;
        slot.set(moving);slot.setChanged();save(true);updateResult();return original;
    }
    @Override public boolean clickMenuButton(Player player,int button){
        if(!stillValid(player))return false;
        if(button==SCROLL_UP||button==SCROLL_DOWN||(button>=SCROLL_TO&&button<=SCROLL_TO+maxRow)){
            firstRow=Math.max(0,Math.min(maxRow,button==SCROLL_UP?firstRow-1:button==SCROLL_DOWN?firstRow+1:button-SCROLL_TO));bagPage.setFirstRow(firstRow);refreshBag();if(isMeView() && player instanceof ServerPlayer server)MePackets.sendState(server,this,bagPage);broadcastChanges();return true;
        }
        if(!getCarried().isEmpty())return false;
        switch(button){
            case OUTPUT_TARGET->{
                if (isMeView()) state.outputToMe = !state.outputToMe;
                else state.outputToBag = !state.outputToBag;
            }
            case REFILL->state.refill=!state.refill;
            case CLEAR->{
                if (isMeView()) {
                    if (!clearGridToMe(ingredientNetwork())) status("The ME network could not accept all crafting ingredients.");
                    break;
                }
                var before=BagWorldDataManager.get().craftingSnapshot(bag);var inventory=playerCopy();if(before==null||!commit(before,inventory,CraftingPlan.clear(before,inventory,gridCopy()),true)){status("No room to return crafting ingredients.");return false;}}
            case STOCK->{if(!stockInternal()){status("No room to return crafting remainders.");return false;}}
            case PREVIOUS,NEXT->{if(recipes.isEmpty())return false;selected=Math.floorMod(selected+(button==NEXT?1:-1),recipes.size());chosen=null;}
            default->{return false;}
        }
        save(false);updateResult();return true;
    }
    @Override public boolean stillValid(Player player){
        if(bag==null||!(player instanceof ServerPlayer)||player.isSpectator())return false;
        var db=BagWorldDataManager.get();var record=db.getRecord(bag);if(record==null||!record.getOwnerId().equals(player.getUUID()))return false;
        if (!com.adventurersbag.rooms.BagAccess.canBuild(player, bag)) return false;
        if (com.adventurersbag.equipment.ShoulderBag.carries(player, bag, db)) return true;
        if (com.adventurersbag.entity.PlacedBag.accessible(player, bag, db)) return true;
        for(int i=0;i<player.getInventory().getContainerSize();i++){var stack=player.getInventory().getItem(i);if(bag.equals(BagItem.getBagId(stack))&&BagItem.isCurrent(stack,db))return true;}return false;
    }
    public void syncNetworkView(ServerPlayer server) {
        if (isMeView()) MePackets.sendState(server, this, bagPage);
    }

    private void refreshBag(){if(bagPage!=null){bagPage.refreshFromDatabase();maxRow=bagPage.getMaxFirstRow();firstRow=Math.min(firstRow,maxRow);}}
    @Override public void broadcastChanges() {
        if (bagPage != null && ++bagRefresh % 20 == 0) {
            if (isMeView() && player instanceof ServerPlayer server) {
                bagPage.network().refresh();
                refreshBag();
                MePackets.sendState(server, this, bagPage);
            } else refreshBag();
        }
        super.broadcastChanges();
    }
    @Override public void removed(Player player){if(storage!=null)save(false);super.removed(player);}
}
