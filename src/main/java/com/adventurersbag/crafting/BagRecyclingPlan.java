package com.adventurersbag.crafting;

import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.*;
import net.minecraft.world.item.crafting.*;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.level.Level;
import java.util.*;

/** Server-side, conservative reversal of ordinary crafting-table recipes. */
public final class BagRecyclingPlan {
    private BagRecyclingPlan() {}
    public record Plan(int consumed, List<ItemStack> outputs) {}

    public static ItemStack enchantmentBook(ItemStack input) {
        var enchants = input.getOrDefault(DataComponents.ENCHANTMENTS, ItemEnchantments.EMPTY);
        if (enchants.isEmpty()) return ItemStack.EMPTY;
        var book = new ItemStack(Items.ENCHANTED_BOOK);
        book.set(DataComponents.STORED_ENCHANTMENTS, enchants);
        return book;
    }

    public static Plan disenchant(ItemStack input) {
        if (input.isEmpty()) return null;
        if(input.is(Items.ENCHANTED_BOOK)) {
            var stored=input.getOrDefault(DataComponents.STORED_ENCHANTMENTS,ItemEnchantments.EMPTY);
            if(stored.isEmpty())return null;
            var chosen=stored.keySet().stream().sorted(Comparator.comparing(e -> e.unwrapKey().map(k -> k.location().toString()).orElse(e.value().description().getString()))).findFirst().orElseThrow();
            var remaining=new ItemEnchantments.Mutable(stored);
            remaining.set(chosen,0);
            var single=new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
            single.set(chosen,stored.getLevel(chosen));
            var stripped=remaining.toImmutable().isEmpty()?new ItemStack(Items.BOOK):input.copyWithCount(1);
            if(!remaining.toImmutable().isEmpty())stripped.set(DataComponents.STORED_ENCHANTMENTS,remaining.toImmutable());
            var extracted=new ItemStack(Items.ENCHANTED_BOOK);
            extracted.set(DataComponents.STORED_ENCHANTMENTS,single.toImmutable());
            return new Plan(1,List.of(stripped,extracted));
        }
        var book = enchantmentBook(input);
        if (book.isEmpty()) return null;
        var stripped = input.copyWithCount(1);
        stripped.set(DataComponents.ENCHANTMENTS, ItemEnchantments.EMPTY);
        return new Plan(1, List.of(stripped, book));
    }

    private static ItemStack normalized(ItemStack stack, ItemStack recipeOutput) {
        var result = stack.copyWithCount(1);
        result.set(DataComponents.ENCHANTMENTS, ItemEnchantments.EMPTY);
        if (!recipeOutput.has(DataComponents.CUSTOM_NAME)) result.remove(DataComponents.CUSTOM_NAME);
        if (!recipeOutput.has(DataComponents.LORE)) result.remove(DataComponents.LORE);
        if (!recipeOutput.has(DataComponents.REPAIR_COST)) result.remove(DataComponents.REPAIR_COST);
        return result;
    }

    private static boolean compatible(ItemStack input, ItemStack crafted) {
        return !input.isEmpty() && !crafted.isEmpty() && !input.is(Items.ENCHANTED_BOOK)
                && input.getCount() >= crafted.getCount() && !input.isDamaged()
                && ItemStack.isSameItemSameComponents(normalized(input, crafted), normalized(crafted, crafted))
                && crafted.getOrDefault(DataComponents.ENCHANTMENTS, ItemEnchantments.EMPTY).isEmpty();
    }

    /** Does not assume an output count of one, or strip arbitrary item data. */
    public static Plan ingredients(ItemStack input, ItemStack crafted, List<ItemStack> ingredients) {
        if (!compatible(input, crafted) || ingredients.isEmpty()) return null;
        var outputs = new ArrayList<ItemStack>();
        for (var ingredient : ingredients) {
            if (ingredient.isEmpty()) continue;
            var existing = outputs.stream().filter(s -> ItemStack.isSameItemSameComponents(s, ingredient)
                    && s.getCount() < s.getMaxStackSize()).findFirst().orElse(null);
            if (existing == null) outputs.add(ingredient.copyWithCount(1));
            else existing.grow(1);
        }
        if (outputs.isEmpty()) return null;
        var book = enchantmentBook(input);
        if (!book.isEmpty()) {
            // A recipe batch must not collapse several enchanted items into a single book.
            if (crafted.getCount() != 1) return null;
            outputs.add(book);
        }
        return new Plan(crafted.getCount(), List.copyOf(outputs));
    }

    public static final int MAX_VARIANTS = 256;

    public static Plan deconstruct(ItemStack input, CraftingRecipe recipe, Level level) {
        return deconstruct(input, recipe, level.registryAccess(), level);
    }

    static Plan deconstruct(ItemStack input, CraftingRecipe recipe, HolderLookup.Provider registries, Level level) {
        var plans = deconstructions(input, recipe, registries, level);
        return plans.isEmpty() ? null : plans.getFirst();
    }

    public static List<Plan> deconstructions(ItemStack input, CraftingRecipe recipe, Level level) {
        return deconstructions(input, recipe, level.registryAccess(), level);
    }

    static List<Plan> deconstructions(ItemStack input, CraftingRecipe recipe, HolderLookup.Provider registries, Level level) {
        if (recipe.getClass() != ShapedRecipe.class && recipe.getClass() != ShapelessRecipe.class) return List.of();
        var ingredients = recipe.getIngredients();
        if (ingredients.isEmpty() || ingredients.size() > 9) return List.of();
        int width = recipe instanceof ShapedRecipe shaped ? shaped.getWidth() : ingredients.size();
        int height = recipe instanceof ShapedRecipe shaped ? shaped.getHeight() : 1;
        if (recipe instanceof ShapedRecipe && (width > 3 || height > 3)) return List.of();
        var declared = recipe.getResultItem(registries);
        // Avoid enumerating alternatives for an incompatible item or incomplete batch.
        if (!compatible(input, declared)) return List.of();
        var groups = new ArrayList<List<ItemStack>>();
        var slots = new int[ingredients.size()];
        Arrays.fill(slots, -1);
        for (int i = 0; i < ingredients.size(); i++) {
            var ingredient = ingredients.get(i);
            if (ingredient.isEmpty()) continue;
            var options = new ArrayList<ItemStack>();
            for (var option : ingredient.getItems()) {
                if (option.isEmpty() || !ingredient.test(option)) continue;
                var sample = option.copyWithCount(1);
                if (options.stream().noneMatch(s -> ItemStack.matches(s, sample))) options.add(sample);
            }
            options.sort(Comparator.<ItemStack, Boolean>comparing(stack ->
                    !net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()).getNamespace().equals("minecraft"))
                    .thenComparing(stack -> net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem())));
            if (options.isEmpty()) return List.of();
            int group = -1;
            for (int g = 0; g < groups.size(); g++) if (sameStacks(groups.get(g), options)) { group = g; break; }
            // Repeated equivalent ingredients choose one material together (e.g. all chest planks).
            if (group < 0) { group = groups.size(); groups.add(List.copyOf(options)); }
            slots[i] = group;
        }
        if (groups.isEmpty()) return List.of();
        var result = new ArrayList<Plan>();
        int[] selected = new int[groups.size()];
        for (int attempt = 0; attempt < MAX_VARIANTS; attempt++) {
            var samples = new ArrayList<ItemStack>();
            for (int group : slots) samples.add(group < 0 ? ItemStack.EMPTY : groups.get(group).get(selected[group]).copy());
            var craft = CraftingInput.of(width, height, samples);
            if (recipe.matches(craft, level)) {
                var assembled = recipe.assemble(craft, registries);
                boolean retained = false;
                for (var remaining : recipe.getRemainingItems(craft)) if (!remaining.isEmpty()) { retained = true; break; }
                if (!retained && ItemStack.matches(declared, assembled)) {
                    var plan = ingredients(input, assembled, samples);
                    if (plan != null && result.stream().noneMatch(p -> samePlan(p, plan))) result.add(plan);
                }
            }
            int group = 0;
            while (group < selected.length && ++selected[group] == groups.get(group).size()) { selected[group] = 0; group++; }
            if (group == selected.length) break;
        }
        return List.copyOf(result);
    }

    private static boolean sameStacks(List<ItemStack> left, List<ItemStack> right) {
        if (left.size() != right.size()) return false;
        for (int i = 0; i < left.size(); i++) if (!ItemStack.matches(left.get(i), right.get(i))) return false;
        return true;
    }

    public static boolean samePlan(Plan left, Plan right) {
        return left != null && right != null && left.consumed() == right.consumed() && sameStacks(left.outputs(), right.outputs());
    }

    /** Detached display stacks, never inventory contents. */
    public static ItemStack[] preview(Plan plan) {
        var result = new ItemStack[10];
        Arrays.fill(result, ItemStack.EMPTY);
        if (plan != null) for (int i = 0; i < Math.min(result.length, plan.outputs().size()); i++) result[i] = plan.outputs().get(i).copy();
        return result;
    }

    /** Preserve material positions while accumulating complete reverse-recipe batches. */
    public static ItemStack[] accumulateOutputs(ItemStack[] current, Plan plan) {
        if (plan == null || plan.outputs().size() > current.length) return null;
        var after = CraftingPlan.copies(current);
        for (int i = 0; i < after.length; i++) {
            var added = i < plan.outputs().size() ? plan.outputs().get(i) : ItemStack.EMPTY;
            if (added.isEmpty()) { if (!after[i].isEmpty()) return null; continue; }
            if (!after[i].isEmpty() && !ItemStack.isSameItemSameComponents(after[i], added)) return null;
            int count = after[i].getCount() + added.getCount();
            if (count > Math.min(64, added.getMaxStackSize())) return null;
            after[i] = added.copyWithCount(count);
        }
        return after;
    }

    /** The preview grid becomes one batch of real outputs; never mix batches. */
    public static ItemStack[] uncraftOutputs(ItemStack[] current,Plan plan){
        if(plan==null)return null;
        for(var stack:current)if(!stack.isEmpty())return null;
        return insertOutputs(current,plan.outputs());
    }
    /** All outputs fit, or nothing changes. */
    public static ItemStack[] insertOutputs(ItemStack[] before, List<ItemStack> outputs) {
        var after = CraftingPlan.copies(before);
        for (var offered : outputs) {
            var left = offered.copy();
            for (int pass = 0; pass < 2; pass++) for (int i = 0; i < after.length && !left.isEmpty(); i++) {
                var current = after[i];
                if (pass == 0 && !current.isEmpty() && ItemStack.isSameItemSameComponents(current, left)) {
                    int count = Math.min(left.getCount(), Math.min(64, current.getMaxStackSize()) - current.getCount());
                    current.grow(count); left.shrink(count);
                } else if (pass == 1 && current.isEmpty()) {
                    int count = Math.min(left.getCount(), Math.min(64, left.getMaxStackSize()));
                    after[i] = left.copyWithCount(count); left.shrink(count);
                }
            }
            if (!left.isEmpty()) return null;
        }
        return after;
    }
}
