package com.mekacrafter.compat.mekanism.client;

import com.mekacrafter.crafting.recipe.RecipePlanner;
import com.mekacrafter.model.ItemIdentity;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.Level;

public final class CraftableItemCatalog {
   private static final Map<ItemIdentity, CraftableItemCatalog.CatalogEntry> CRAFTABLES = new LinkedHashMap<>();
   private static final Map<ItemIdentity,String> IDS = new LinkedHashMap<>();
   public static String recipe(ItemStack stack) { return IDS.getOrDefault(ItemIdentity.of(stack),""); }
   private static int revision;
   private static int cachedRevision = -1;
   private static String cachedQuery = "";
   private static List<ItemStack> cachedResults = List.of();

   private CraftableItemCatalog() {
   }

   public static void rebuild(net.minecraft.world.item.crafting.RecipeMap recipes) {
      CRAFTABLES.clear();
      IDS.clear();
      revision++;
      List<RecipeHolder<? extends Recipe<?>>> holders = new ArrayList<>();
      holders.addAll(recipes.byType(RecipeType.CRAFTING));
      holders.addAll(recipes.byType(RecipeType.STONECUTTING));

      for (RecipeHolder<? extends Recipe<?>> holder : holders) {
         Recipe<?> recipe = holder.value();
         if (RecipePlanner.supportsAutoCrafting(recipe)) {
            ItemStack result = RecipePlanner.resultOf(recipe);
            if (!result.isEmpty()) {
               ItemIdentity identity = ItemIdentity.of(result);
               IDS.putIfAbsent(identity, holder.id().identifier().toString());
               CRAFTABLES.putIfAbsent(identity, CraftableItemCatalog.CatalogEntry.of(result));
            }
         }
      }

      cachedRevision = -1;
      cachedQuery = "";
      cachedResults = List.of();
   }

   public static boolean isCraftable(ItemIdentity identity) {
      Level level = Minecraft.getInstance().level;
      if (level == null) {
         return false;
      }


      return CRAFTABLES.containsKey(identity) || CRAFTABLES.containsKey(ItemIdentity.of(identity.toStack(1)));
   }

   public static List<ItemStack> filtered(String query) {
      Level level = Minecraft.getInstance().level;
      if (level == null) {
         return List.of();
      }


      String normalized = query.trim();
      if (revision == cachedRevision && normalized.equals(cachedQuery)) {
         return cachedResults;
      }

      List<ItemStack> results = new ArrayList<>();
      CraftableItemCatalog.QueryMatcher matcher = CraftableItemCatalog.QueryMatcher.compile(normalized);

      for (CraftableItemCatalog.CatalogEntry entry : CRAFTABLES.values()) {
         if (matcher.matches(entry)) {
            results.add(entry.stack().copy());
         }
      }

      results.sort(Comparator.comparing(stack -> stack.getHoverName().getString(), String.CASE_INSENSITIVE_ORDER));
      cachedRevision = revision;
      cachedQuery = normalized;
      cachedResults = List.copyOf(results);
      return cachedResults;
   }

   private record CatalogEntry(ItemStack stack, String name, String namespace, String itemId, Set<String> tags) {
      private static CraftableItemCatalog.CatalogEntry of(ItemStack stack) {
         String name = stack.getHoverName().getString().toLowerCase();
         String namespace = stack.typeHolder().unwrapKey().map(key -> key.identifier().getNamespace().toLowerCase()).orElse("");
         String itemId = stack.typeHolder().unwrapKey().map(key -> key.identifier().toString().toLowerCase()).orElse("");
         Set<String> tags = new LinkedHashSet<>();
         stack.typeHolder().tags().<Identifier>map(TagKey::location).map(location -> "#" + location.toString().toLowerCase()).forEach(tags::add);
         return new CraftableItemCatalog.CatalogEntry(stack.copy(), name, namespace, itemId, Set.copyOf(tags));
      }
   }

   private interface QueryMatcher {
      boolean matches(CraftableItemCatalog.CatalogEntry var1);

      static CraftableItemCatalog.QueryMatcher compile(String rawQuery) {
         String normalized = rawQuery.toLowerCase().trim();
         if (normalized.isEmpty()) {
            return entry -> true;
         }

         if (normalized.startsWith("@")) {
            String[] parts = normalized.substring(1).split(" ", 2);
            QueryMatcher rest = compile(parts.length == 1 ? "" : parts[1]);
            return entry -> entry.namespace().contains(parts[0]) && rest.matches(entry);
         }

         if (normalized.startsWith("#")) {
            return entry -> entry.tags().contains(normalized);
         }

         String regexPattern = regexPattern(normalized);
         if (regexPattern != null) {
            try {
               Pattern pattern = Pattern.compile(regexPattern, 2);
               return entry -> matchesRegex(entry, pattern);
            } catch (PatternSyntaxException ignored) {
               return entry -> false;
            }
         } else {
            return entry -> entry.name().contains(normalized) || com.mekacrafter.client.Pinyin.matches(entry.name(), normalized)
               || entry.namespace().contains(normalized)
               || entry.itemId().contains(normalized)
               || entry.tags().stream().anyMatch(tag -> tag.contains(normalized));
         }
      }

      private static String regexPattern(String normalized) {
         if (normalized.startsWith("re:")) {
            return normalized.substring(3).trim();
         } else {
            return normalized.length() >= 2 && normalized.startsWith("/") && normalized.endsWith("/") ? normalized.substring(1, normalized.length() - 1) : null;
         }
      }

      private static boolean matchesRegex(CraftableItemCatalog.CatalogEntry entry, Pattern pattern) {
         return pattern.matcher(entry.name()).find()
            || pattern.matcher(entry.namespace()).find()
            || pattern.matcher(entry.itemId()).find()
            || entry.tags().stream().anyMatch(tag -> pattern.matcher(tag).find());
      }
   }
}
