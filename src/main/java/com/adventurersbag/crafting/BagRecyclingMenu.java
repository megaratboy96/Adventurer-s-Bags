package com.adventurersbag.crafting;

import com.adventurersbag.data.BagWorldDataManager;
import com.adventurersbag.compat.MePackets;
import com.adventurersbag.compat.MeNetwork;
import com.adventurersbag.compat.MeService;
import com.adventurersbag.compat.MeTransfer;
import com.adventurersbag.item.BagItem;
import com.adventurersbag.menu.ReadOnlyBagPage;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.*;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeType;
import java.util.*;

/** Real input and output slots persist; processing is one server-side transaction. */
public final class BagRecyclingMenu extends AbstractContainerMenu {
    public static final int PROCESS=0,PREVIOUS=1,NEXT=2,OUTPUT_TARGET=3,SCROLL_UP=80,SCROLL_DOWN=81,SCROLL_TO=100;
    public static final int BAG_START=47,BAG_END=101,PREVIEW_START=101,BOOK_SLOT=111;
    private final com.adventurersbag.menu.BagQuickCraft quickCraft = new com.adventurersbag.menu.BagQuickCraft();
    private final Player player;
    private final UUID bag;
    private final BagCraftingData data;
    private final BagCraftingData.State state;
    private final SimpleContainer work;
    private final ReadOnlyBagPage bagPage;
    private final SimpleContainer preview=new SimpleContainer(10);
    private int consumed;
    private boolean blockedByPolicy;
    private boolean bookRequired;
    private int mode,firstRow,maxRow,selected,recipeCount,refresh,networkMode;
    private final com.adventurersbag.menu.ExpandedSlotCounts expandedCounts = new com.adventurersbag.menu.ExpandedSlotCounts();
    public static final int INPUT_X = 229, INPUT_Y = 42;
    public static final int OUTPUT_X = 211, OUTPUT_Y = 63;
    public static final int EXTRA_X = 229, EXTRA_Y = 118;

    private boolean requiresBook() {
        return data == null ? bookRequired : com.adventurersbag.config.BagConfigFiles.disenchantingRequiresBook();
    }

    public boolean showsBookSlot() {
        return mode == 1 && (requiresBook() || !work.getItem(3).isEmpty());
    }

    public boolean outputToMe() { return isMeView() && state.outputToMe; }
    public boolean outputToStorage() { return isMeView() ? outputToMe() : state.outputToBag; }
    public String outputDestination() {
        if (!outputToStorage()) return "Your inventory";
        return isMeView() ? "ME Network" : "Bag";
    }

    public com.adventurersbag.compat.MeTerminalView networkView() {
        return bagPage == null ? null : bagPage.network();
    }

    public boolean isMeView() { return networkMode != 0; }

    public int expandedStoredCount(int slot) {
        return slot >= BAG_START && slot < BAG_END ? expandedCounts.get(bagPage, slot - BAG_START) : 0;
    }
    private boolean suppress=true;
    private record Choice(String id, BagRecyclingPlan.Plan plan) {}
    private List<Choice> choices=List.of();
    private ItemStack lastInput=ItemStack.EMPTY;
    public BagRecyclingMenu(int id,Inventory inventory){this(id,inventory,null,0);}
    public BagRecyclingMenu(int id,Inventory inventory,UUID bag,int mode){
        this(id, inventory, bag, mode, null, 0);
    }
    public BagRecyclingMenu(int id, Inventory inventory, UUID bag, int mode, com.adventurersbag.compat.MeTerminalView networkView, int startingRow) {
        super(mode==1?com.adventurersbag.menu.AdventurersBagMenus.DISENCHANTING.get():com.adventurersbag.menu.AdventurersBagMenus.RECYCLING.get(),id);
        this.player=inventory.player;this.bag=bag;this.mode=mode;
        data=player instanceof ServerPlayer server&&bag!=null?BagCraftingData.get(server.getServer()):null;
        state=data==null?new BagCraftingData.State():data.state(bag);
        bagPage=data==null?null:new ReadOnlyBagPage(BagWorldDataManager.get(),bag,player.getUUID(),0,com.adventurersbag.data.BagExtrasData.forServer(((ServerPlayer)player).getServer()));
        if (networkView != null && bagPage != null && player instanceof ServerPlayer server && MeService.hasRoom(server, bag)) {
            networkMode = 1;
            bagPage.setNetworkMode(networkView);
            firstRow = Math.max(0, Math.min(startingRow, bagPage.getMaxFirstRow()));
            bagPage.setFirstRow(firstRow);
        }
        Container bagView=bagPage==null?new SimpleContainer(54):bagPage;
        maxRow=bagPage==null?10:bagPage.getMaxFirstRow();
        work=new SimpleContainer(mode==1?4:11){@Override public void setChanged(){super.setChanged();if(!suppress&&data!=null){save();updateChoices(true);}}};
        addSlot(new Slot(work,0,INPUT_X,INPUT_Y){@Override public boolean mayPlace(ItemStack stack){return !(stack.getItem() instanceof BagItem);}});
        var unused=new SimpleContainer(8);
        for(int i=0;i<10;i++){
            final boolean active=mode==0||i<2,overflow=mode==0&&i==9;
            var container=active?work:unused;
            int index=active?i+1:i-2;
            int x = active ? outputX(mode, i) : -10000;
            int y = active ? outputY(mode, i) : -10000;
            addSlot(new Slot(container,index,x,y){
                @Override public boolean mayPlace(ItemStack stack){return false;}
                @Override public boolean mayPickup(Player player){return active;}
                @Override public boolean isActive(){return active&&(!overflow||hasItem()||!preview.getItem(9).isEmpty());}
            });
        }
        for(int row=0;row<3;row++)for(int col=0;col<9;col++)addSlot(new Slot(inventory,col+row*9+9,8+col*18,140+row*18));
        for(int col=0;col<9;col++)addSlot(new Slot(inventory,col,8+col*18,198));
        for(int i=0;i<54;i++)addSlot(new Slot(bagView,i,8+i%9*18,18+i/9*18){@Override public boolean mayPlace(ItemStack stack){return bagPage == null ? !(stack.getItem() instanceof BagItem) : bagPage.canPlaceItem(getSlotIndex(), stack);}});
        for(int i=0;i<10;i++)addSlot(new Slot(preview,i,-10000,-10000){
            @Override public boolean mayPlace(ItemStack stack){return false;}
            @Override public boolean mayPickup(Player player){return false;}
            @Override public boolean isActive(){return false;}
        });
        addSlot(new Slot(mode==1?work:new SimpleContainer(4),3,211,INPUT_Y){
            @Override public boolean mayPlace(ItemStack stack){return mode==1&&requiresBook()&&stack.is(net.minecraft.world.item.Items.BOOK);}
            @Override public boolean isActive(){return showsBookSlot();}
        });
        addDataSlot(new DataSlot(){public int get(){return consumed;}public void set(int v){consumed=v;}});
        addDataSlot(new DataSlot(){public int get(){return BagRecyclingMenu.this.mode;}public void set(int v){BagRecyclingMenu.this.mode=v;}});
        addDataSlot(new DataSlot(){public int get(){return firstRow;}public void set(int v){firstRow=v;}});
        addDataSlot(new DataSlot(){public int get(){return maxRow;}public void set(int v){maxRow=v;}});
        addDataSlot(new DataSlot(){public int get(){return selected;}public void set(int v){selected=v;}});
        addDataSlot(new DataSlot(){public int get(){return recipeCount;}public void set(int v){recipeCount=v;}});
        addDataSlot(new DataSlot() {
            @Override public int get() { return networkMode; }
            @Override public void set(int value) { networkMode = value; }
        });
        addDataSlot(new DataSlot(){public int get(){return state.outputToBag?1:0;}public void set(int v){state.outputToBag=v!=0;}});
        addDataSlot(new DataSlot(){public int get(){return state.outputToMe?1:0;}public void set(int v){state.outputToMe=v!=0;}});
        addDataSlot(new DataSlot() {
            @Override public int get() { return requiresBook() ? 1 : 0; }
            @Override public void set(int value) { bookRequired = value != 0; }
        });
        expandedCounts.register(bagPage, this::addDataSlot);
        for(int i=0;i<work.getContainerSize();i++)work.setItem(i,savedItems()[i].copy());
        suppress=false;updateChoices(false);
    }
    public static int outputX(int mode, int slot) {
        return mode == 1 ? 220 + slot * 18 : slot == 9 ? EXTRA_X : OUTPUT_X + slot % 3 * 18;
    }

    public static int outputY(int mode, int slot) {
        return mode == 1 ? 71 : slot == 9 ? EXTRA_Y : OUTPUT_Y + slot / 3 * 18;
    }

    public boolean hasOutputs(){for(int i=1;i<(mode==1?3:work.getContainerSize());i++)if(!work.getItem(i).isEmpty())return true;return false;}
    public UUID bagId(){return bag;}
    public ItemStack preview(int index){return preview.getItem(index);}
    public int consumed(){return consumed;}
    public int mode(){return mode;} // 0 deconstruct, 1 disenchant
    public int firstRow(){return firstRow;}public int maxRow(){return maxRow;}
    public int recipeCount(){return recipeCount;}public int selected(){return selected;}
    private ItemStack[] savedItems(){return mode==1?state.disenchant:state.work;}
    private void save(){if(data!=null){for(int i=0;i<work.getContainerSize();i++)savedItems()[i]=work.getItem(i).copy();data.setDirty();}}
    private void status(String text){if(player instanceof ServerPlayer server)CraftingPackets.status(server,text.length()>500?text.substring(0,497)+"...":text);}
    private void updateChoices(boolean announce){updateChoices(announce,false);}
    private void updateChoices(boolean announce,boolean force){
        if(data==null)return;
        var input=work.getItem(0);
        if(!force&&ItemStack.matches(lastInput,input)){updatePreview();return;}
        lastInput=input.copy();
        String previous=choices.isEmpty()?null:choices.get(Math.min(selected,choices.size()-1)).id();
        var found=new ArrayList<Choice>();
        blockedByPolicy=false;
        if(!input.isEmpty()){
            if(mode==1){var plan=BagRecyclingPlan.disenchant(input);if(plan!=null)found.add(new Choice("Disenchant",plan));}
            else for(var recipe:player.level().getRecipeManager().getAllRecipesFor(RecipeType.CRAFTING).stream()
                    .filter(holder -> holder.value().getResultItem(player.level().registryAccess()).is(input.getItem()))
                    .sorted(Comparator.comparing(net.minecraft.world.item.crafting.RecipeHolder::id)).toList()){
                if(com.adventurersbag.config.BagConfigFiles.excludedRecipe(recipe.id().toString(),net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(input.getItem()).toString())){blockedByPolicy=true;continue;}
                var variants=BagRecyclingPlan.deconstructions(input,recipe.value(),player.level());
                for(int i=0;i<variants.size();i++)found.add(new Choice(recipe.id()+" / "+i,variants.get(i)));
            }
        }
        found.sort(Comparator.<Choice, Boolean>comparing(choice -> !choice.id().startsWith("minecraft:"))
                .thenComparing(choice -> choice.plan().outputs().stream().anyMatch(stack ->
                        !net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()).getNamespace().equals("minecraft"))));
        choices=List.copyOf(found);recipeCount=choices.size();selected=0;
        if(previous!=null)for(int i=0;i<choices.size();i++)if(choices.get(i).id().equals(previous))selected=i;
        updatePreview();
        if(announce)announce();
    }
    private void updatePreview(){
        var plan=mode==1||choices.isEmpty()?null:choices.get(selected).plan();
        consumed=plan==null?0:plan.consumed();
        var display=BagRecyclingPlan.preview(plan);
        for(int i=0;i<10;i++)preview.setItem(i,display[i]);
    }
    private void announce(){
        if(choices.isEmpty()&&blockedByPolicy){status("Uncrafting this item or recipe is disabled by the server.");return;}
        if(choices.isEmpty()){status(mode==1?(requiresBook() ? "Insert an enchanted item or enchanted book, plus an ordinary book." : "Insert an enchanted item or enchanted book."):"No safe reverse recipe: use an undamaged item and the full crafted batch. Special recipes and recipes with retained tools/containers are unsupported.");return;}
        var choice=choices.get(selected);StringJoiner outputs=new StringJoiner(", ");
        for(var stack:choice.plan.outputs())outputs.add(stack.getCount()+" "+stack.getHoverName().getString());
        status(choice.id+" — consumes "+choice.plan.consumed()+"; returns "+outputs);
    }
    private ItemStack[] outputContents() {
        var result = new ItemStack[10];
        for (int i=0;i<10;i++) result[i]=work.getItem(i+1).copy();
        return result;
    }

    /** Result clicks and bulk actions consume input only after every output has a home. */
    private void takeUncraftResult(int index, boolean bulk) {
        if(!WorkbenchModes.enabled(0)){
            // Previously generated outputs remain collectible; no new input can be consumed.
            if(work.getItem(index+1).isEmpty()){status("Uncrafting is disabled by the server.");return;}
            super.clicked(index+1,0,bulk?ClickType.QUICK_MOVE:ClickType.PICKUP,player);
            save();refreshBag();broadcastFullState();return;
        }
        var shown=choices.isEmpty()?null:choices.get(selected).plan();
        updateChoices(false,true);
        var plan=choices.isEmpty()?null:choices.get(selected).plan();
        if (outputToMe()) {
            uncraftToMe(BagRecyclingPlan.samePlan(shown, plan) ? plan : null, bulk);
            return;
        }
        if (bulk) {
            if (!getCarried().isEmpty()) { status("Place the item on your cursor first."); return; }
            var db=BagWorldDataManager.get();
            var before=db.craftingSnapshot(bag);
            if(before==null)return;
            var candidate=before.copy();
            boolean toBag = outputToStorage();
            var inventory=new ItemStack[27];
            for(int i=0;i<27;i++)inventory[i]=player.getInventory().getItem(i+9).copy();
            // Pending materials were already paid for. Include them without consuming input again.
            for(var stack:outputContents()) {
                var left=toBag?candidate.insert(stack):CraftingPlan.insertPlayer(inventory,stack);
                if(!left.isEmpty()){status("Make room in the selected destination first. Nothing was consumed.");return;}
            }
            int batches=0;
            if(BagRecyclingPlan.samePlan(shown,plan)) {
                int limit=work.getItem(0).getCount()/plan.consumed();
                for(int n=0;n<limit;n++) {
                    var next=candidate.copy();var nextInventory=CraftingPlan.copies(inventory);boolean fits=true;
                    for(var stack:plan.outputs()) {
                        var left=toBag?next.insert(stack):CraftingPlan.insertPlayer(nextInventory,stack);
                        if(!left.isEmpty()){fits=false;break;}
                    }
                    if(!fits)break;
                    candidate=next;inventory=nextInventory;batches++;
                }
            }
            if(batches==0&&!hasOutputs()){status("No complete recipe fits in the selected destination.");return;}
            if(toBag&&!db.commitCrafting(bag,before,candidate)){status("Storage changed. Please try again.");return;}
            suppress=true;
            try {
                if(batches>0)work.removeItem(0,batches*plan.consumed());
                for(int i=1;i<11;i++)work.setItem(i,ItemStack.EMPTY);
                if(!toBag)for(int i=0;i<27;i++)player.getInventory().setItem(i+9,inventory[i]);
                player.getInventory().setChanged();
            } finally { suppress=false; }
            status("Uncrafted "+batches+" recipe batches to "+(toBag?"the bag.":"your inventory."));
        } else {
            var pending=work.getItem(index+1);
            if(!pending.isEmpty()) { super.clicked(index+1,0,ClickType.PICKUP,player); }
            else {
                if(!BagRecyclingPlan.samePlan(shown,plan)||index>=plan.outputs().size())return;
                var result=plan.outputs().get(index);var held=getCarried();
                if(!held.isEmpty()&&(!ItemStack.isSameItemSameComponents(held,result)||held.getCount()+result.getCount()>held.getMaxStackSize()))return;
                var after=BagRecyclingPlan.accumulateOutputs(outputContents(),plan);
                if(after==null){status("Collect the remaining materials to make room for another recipe.");return;}
                suppress=true;
                try {
                    work.removeItem(0,plan.consumed());
                    setCarried(result.copyWithCount(held.getCount()+result.getCount()));
                    after[index]=ItemStack.EMPTY;
                    for(int i=0;i<10;i++)work.setItem(i+1,after[i]);
                } finally { suppress=false; }
            }
        }
        save();updateChoices(false);refreshBag();broadcastFullState();
    }

    private void uncraftToMe(BagRecyclingPlan.Plan plan, boolean bulk) {
        if (!getCarried().isEmpty()) { status("Place the item on your cursor first."); return; }
        var server = (ServerPlayer) player;
        var network = MeService.linkedNetwork(server, bag);
        if (network == null) { status("ME network unavailable."); return; }
        int batches = 0;
        boolean hadPending = hasOutputs();
        suppress = true;
        try {
            flushMeOutputs(network);
            if (!hasOutputs() && plan != null && (bulk || !hadPending)) {
                int limit = Math.min(bulk ? Integer.MAX_VALUE : 1, work.getItem(0).getCount() / plan.consumed());
                while (batches < limit && plan.outputs().stream().allMatch(
                        stack -> network.insert(stack.copy(), true) >= stack.getCount())) {
                    // Keep every paid-for output in the workbench until the network confirms receipt.
                    work.removeItem(0, plan.consumed());
                    for (int i = 0; i < plan.outputs().size(); i++) work.setItem(i + 1, plan.outputs().get(i).copy());
                    batches++;
                    flushMeOutputs(network);
                    if (hasOutputs()) break;
                }
            }
        } finally {
            suppress = false;
            save();
        }
        updateChoices(false);
        networkView().refresh();
        refreshBag();
        syncNetworkView(server);
        broadcastFullState();
        if (hasOutputs()) status("The ME network is full. Remaining materials are in the output slots.");
        else if (batches > 0) status("Uncrafted " + batches + " recipe batches to the ME network.");
        else if (hadPending) status("Moved the remaining materials to the ME network.");
        else if (plan != null) status("The ME network could not accept a complete recipe batch.");
    }

    private void flushMeOutputs(MeNetwork network) {
        for (int slot = 1; slot <= 10; slot++) {
            var stack = work.getItem(slot);
            if (stack.isEmpty()) continue;
            int inserted = MeTransfer.accepted(stack.getCount(), network.insert(stack.copy(), false));
            if (inserted > 0) work.setItem(slot, stack.copyWithCount(stack.getCount() - inserted));
        }
    }

    private void process(){
        if(!WorkbenchModes.enabled(mode)){status("This workbench mode is disabled by the server.");return;}
        if (mode == 0 && outputToMe()) {
            takeUncraftResult(0, false);
            return;
        }
        boolean consumeBook = mode == 1 && requiresBook();
        if(consumeBook&&!work.getItem(3).is(net.minecraft.world.item.Items.BOOK)){
            status("Place an ordinary book in the book slot first.");return;
        }
        if(mode==0&&hasOutputs()){status("Collect the uncrafted items before uncrafting another batch.");return;}
        var shown=choices.isEmpty()?null:choices.get(selected).plan();
        updateChoices(false,true);if(choices.isEmpty()){announce();broadcastChanges();return;}
        var plan=choices.get(selected).plan;
        if(!BagRecyclingPlan.samePlan(shown,plan)){status("Recipe changed. Review the updated preview, then click Uncraft again.");broadcastChanges();return;}var before=new ItemStack[mode==1?2:10];
        for(int i=0;i<before.length;i++)before[i]=work.getItem(i+1).copy();
        var after=mode==0?BagRecyclingPlan.uncraftOutputs(before,plan):BagRecyclingPlan.insertOutputs(before,plan.outputs());
        if(after==null){status("Make room in the output slots first. Nothing was consumed.");return;}
        suppress=true;
        try{work.removeItem(0,plan.consumed());if(consumeBook)work.removeItem(3,1);for(int i=0;i<after.length;i++)work.setItem(i+1,after[i]);}finally{suppress=false;}
        save();updateChoices(true);refreshBag();broadcastChanges();status(mode==1?"Enchantments extracted. Collect the two outputs before continuing.":"Item deconstructed. Take the recovered materials from the output slots.");
    }
    @Override public boolean clickMenuButton(Player player,int button){
        if(!stillValid(player))return false;
        if(button==SCROLL_UP||button==SCROLL_DOWN||(button>=SCROLL_TO&&button<=SCROLL_TO+maxRow)){
            firstRow=Math.max(0,Math.min(maxRow,button==SCROLL_UP?firstRow-1:button==SCROLL_DOWN?firstRow+1:button-SCROLL_TO));bagPage.setFirstRow(firstRow);refreshBag();syncNetworkView((ServerPlayer) player);broadcastChanges();return true;
        }
        if(!getCarried().isEmpty())return false;
        if(button==OUTPUT_TARGET){
            if (isMeView()) state.outputToMe = !state.outputToMe;
            else state.outputToBag = !state.outputToBag;
            save();broadcastChanges();return true;
        }
        if(button==PROCESS){process();return true;}
        if(button==PREVIOUS||button==NEXT){updateChoices(false,true);if(choices.isEmpty())return false;selected=Math.floorMod(selected+(button==NEXT?1:-1),choices.size());updatePreview();announce();broadcastChanges();return true;}
        return false;
    }
    @Override public void clicked(int slot,int button,ClickType type,Player player){
        if (player.level().isClientSide()) {
            if (type == ClickType.QUICK_CRAFT) { super.clicked(slot, button, type, player); return; }
            if (isMeView() && slot >= BAG_START && slot < BAG_END) {
                if (type == ClickType.PICKUP && (button == 0 || button == 1) && getCarried().isEmpty()) {
                    ItemStack stack = getSlot(slot).getItem();
                    if (!stack.isEmpty()) setCarried(stack.copyWithCount(button == 1 ? (stack.getCount()+1)/2 : stack.getCount()));
                }
            } else if (isMeView() && slot < PREVIEW_START) super.clicked(slot,button,type,player);
            return;
        }
        if(!stillValid(player))return;
        if (type == ClickType.QUICK_CRAFT) {
            quickCraft.handle(this, bagPage, player, slot, button, BAG_START);
            save();
            refreshBag();
            broadcastFullState();
            return;
        }
        quickCraft.reset();
        if((slot>=PREVIEW_START&&slot!=BOOK_SLOT)||(slot>=0&&slot<11&&!getSlot(slot).isActive()))return;
        if(mode==0&&slot>=1&&slot<=10&&(type==ClickType.PICKUP||type==ClickType.QUICK_MOVE)){takeUncraftResult(slot-1,type==ClickType.QUICK_MOVE);return;}
        if(slot>=BAG_START&&slot<BAG_END){
            int display=slot-BAG_START;
            if(type==ClickType.PICKUP&&(button==0||button==1)){
                var held=getCarried();
                if(held.isEmpty()){var preview=bagPage.getItem(display);setCarried(bagPage.withdraw(player,display,button==1?(preview.getCount()+1)/2:preview.getMaxStackSize()));}
                else if(bagPage.canPlaceItem(display, held)){
                    var existing=bagPage.getItem(display);
                    if(isMeView()||existing.isEmpty()||ItemStack.isSameItemSameComponents(existing,held)){
                        var offered=held.copyWithCount(button==1?1:held.getCount());var left=bagPage.deposit(player,display,offered);var remaining=held.copy();remaining.shrink(offered.getCount()-left.getCount());setCarried(remaining);
                    } else if (button == 0) {
                        var swapped = com.adventurersbag.menu.FilteredBagSwap.exchange(bagPage.getDatabase(), bag,
                                bagPage.logicalSlot(display), held, bagPage::matchesSearch);
                        if (swapped != null) setCarried(swapped);
                    }
                }
            }else if(type==ClickType.QUICK_MOVE)quickMoveStack(player,slot);
            refreshBag();syncNetworkView((ServerPlayer) player);broadcastFullState();return;
        }
        super.clicked(slot,button,type,player);save();refreshBag();broadcastChanges();
    }
    @Override public boolean canDragTo(Slot slot) {
        return (!isMeView() || slot.index < BAG_START || slot.index >= BAG_START + 54) && super.canDragTo(slot);
    }
    @Override public boolean canTakeItemForPickAll(ItemStack stack,Slot slot){return slot.isActive()&&slot.index<BAG_START&&super.canTakeItemForPickAll(stack,slot);}
    @Override public ItemStack quickMoveStack(Player player,int index){
        if(index<0||(index>=PREVIEW_START&&index!=BOOK_SLOT)||!getSlot(index).isActive()||!stillValid(player))return ItemStack.EMPTY;
        if(index==BOOK_SLOT){
            var slot=getSlot(index);var original=slot.getItem().copy();var moving=original.copy();
            if(!moveItemStackTo(moving,11,BAG_START,false))return ItemStack.EMPTY;
            slot.set(moving);save();broadcastChanges();return original;
        }
        if(index>=BAG_START){
            if(!getCarried().isEmpty())return ItemStack.EMPTY;
            int display=index-BAG_START,logical=bagPage.logicalSlot(display);if(logical<0)return ItemStack.EMPTY;
            var stack=bagPage.getItem(display).copy();if(stack.isEmpty())return ItemStack.EMPTY;
            var inventory=new ItemStack[36];
            for(int i=0;i<36;i++)inventory[i]=player.getInventory().getItem(i).copy();
            var after=CraftingPlan.copies(inventory);
            int accepted=stack.getCount()-CraftingPlan.insertPlayer(after,stack).getCount();
            if(accepted<=0)return ItemStack.EMPTY;
            if (isMeView()) {
                ItemStack extracted = bagPage.withdraw(player, display, accepted);
                if (extracted.isEmpty()) return ItemStack.EMPTY;
                after = inventory;
                CraftingPlan.insertPlayer(after, extracted);
            } else {
                var before=BagWorldDataManager.get().craftingSnapshot(bag);
                if(before==null)return ItemStack.EMPTY;
                var candidate=before.copy();
                candidate.extract(logical,accepted);
                if(!BagWorldDataManager.get().commitCrafting(bag,before,candidate))return ItemStack.EMPTY;
            }
            for(int i=0;i<36;i++)player.getInventory().setItem(i,after[i]);
            player.getInventory().setChanged();
            refreshBag();
            broadcastChanges();
            return ItemStack.EMPTY;
        }
        var slot=slots.get(index);var original=slot.getItem().copy();if(original.isEmpty())return ItemStack.EMPTY;var moving=original.copy();
        if(index<11)moving=BagWorldDataManager.get().insert(bag,moving);
        else {if(moving.getItem() instanceof BagItem)return ItemStack.EMPTY;
            if(mode==1&&requiresBook()&&moving.is(net.minecraft.world.item.Items.BOOK))moveItemStackTo(moving,BOOK_SLOT,BOOK_SLOT+1,false);
            else moveItemStackTo(moving,0,1,false);}
        if(moving.getCount()==original.getCount())return ItemStack.EMPTY;
        slot.set(moving);slot.setChanged();save();refreshBag();broadcastChanges();return original;
    }
    @Override public boolean stillValid(Player player){
        if(bag==null||!(player instanceof ServerPlayer)||player.isSpectator())return false;
        var db=BagWorldDataManager.get();var record=db.getRecord(bag);if(record==null||!record.getOwnerId().equals(player.getUUID()))return false;
        if (!com.adventurersbag.rooms.BagAccess.canBuild(player, bag)) return false;
        if (com.adventurersbag.equipment.ShoulderBag.carries(player, bag, db)) return true;
        if (com.adventurersbag.entity.PlacedBag.accessible(player, bag, db)) return true;
        for(int i=0;i<player.getInventory().getContainerSize();i++){var stack=player.getInventory().getItem(i);if(bag.equals(BagItem.getBagId(stack))&&BagItem.isCurrent(stack,db))return true;}return false;
    }
    private void refreshBag(){if(bagPage!=null){bagPage.refreshFromDatabase();maxRow=bagPage.getMaxFirstRow();firstRow=Math.min(firstRow,maxRow);}}
    public void syncNetworkView(ServerPlayer server) {
        if (isMeView()) MePackets.sendState(server, this, bagPage);
    }

    @Override public void broadcastChanges() {
        if (bagPage != null && ++refresh % 20 == 0) {
            if (isMeView()) bagPage.network().refresh();
            refreshBag();
            syncNetworkView((ServerPlayer) player);
        }
        super.broadcastChanges();
    }
    @Override public void removed(Player player){save();super.removed(player);}
}
