package com.mekacrafter.crafting.recipe;

import com.mekacrafter.crafting.job.AutoCraftJob;
import com.mekacrafter.crafting.request.AutoCraftRequest;
import com.mekacrafter.crafting.simulation.QioInventorySnapshot;
import com.mekacrafter.model.ItemIdentity;
import com.mekacrafter.model.StackAmount;
import com.mekacrafter.util.LangKeys;
import com.mekacrafter.util.ModLog;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.Map.Entry;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.item.crafting.StonecutterRecipe;
import net.minecraft.world.item.crafting.display.SlotDisplay;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.common.crafting.ICustomIngredient;
import org.jetbrains.annotations.Nullable;

public final class RecipePlanner {
   public static final int DEFAULT_PREVIEW_SUPPORT_DEPTH = 7;
   public static final int DEFAULT_PREVIEW_SUPPORT_OPTIONS = 8;
   private static final long BASE_MAX_PLAN_TIME_NANOS = 12000000L;
   private static final long MAX_MAX_PLAN_TIME_NANOS = 35000000L;
   private static final int MAX_INGREDIENT_OPTIONS = 24;
   private static final int MAX_DEPTH_SCAN = 12;
   private static final long QUICK_PLAN_TIME_NANOS = 2000000000L;
   private static final long ESTIMATE_MAX_TIME_NANOS = 10000000000L;
   private static final int MAX_VISIBLE_VARIANT_MISSING = 8;
   private static final int MAX_DEPTH_SCORE = 10000;
   private static final Map<RecipeManager, RecipePlanner.RecipeIndex> RECIPE_INDEX_CACHE = Collections.synchronizedMap(new WeakHashMap<>());
   private final Level level;
   private String rootRecipe = "";
   private final int maxPlanOperations;
   private final long maxPlanTimeNanos;
   private final Map<ItemIdentity, Integer> depthCache = new LinkedHashMap<>();
   private final Map<ItemIdentity, List<RecipeHolder<? extends Recipe<?>>>> candidateCache = new LinkedHashMap<>();
   private final Map<ItemIdentity, Boolean> baseMaterialCache = new LinkedHashMap<>();
   private final Map<Ingredient, List<ItemIdentity>> ingredientOptionsCache = new java.util.IdentityHashMap<>();
   private final Map<RecipePlanner.ProductionQuery, String> structuralFailureCache = new LinkedHashMap<>();

   public RecipePlanner(Level level, int maxPlanOperations, long maxPlanTimeNanos) {
      this.level = level;
      this.maxPlanOperations = maxPlanOperations;
      this.maxPlanTimeNanos = maxPlanTimeNanos > 0L ? maxPlanTimeNanos : planningTimeBudgetNanos(maxPlanOperations);
   }

   public CraftPlanResult planSnapshotAware(AutoCraftRequest request, QioInventorySnapshot snapshot, List<AutoCraftJob> existingJobs) {
      return this.planSnapshotAware(request, snapshot, existingJobs, "snapshot");
   }

   private CraftPlanResult planSnapshotAware(AutoCraftRequest request, QioInventorySnapshot snapshot, List<AutoCraftJob> existingJobs, String sourceName) {
      if (request.amount() <= 0L) {
         return CraftPlanResult.failure(LangKeys.INVALID_AMOUNT, List.of());
      }

      ModLog.debug("Planning request for {} x{} against {}", describe(request.target()), request.amount(), sourceName);
      RecipePlanner.PlannerState queueReservation = this.reserveQueue(snapshot, existingJobs);
      if (queueReservation == null) {
         ModLog.debug("Planning failed for {} x{} because earlier queued jobs could not be reserved", describe(request.target()), request.amount());
         return CraftPlanResult.failure(LangKeys.UNABLE_TO_PLAN, List.of());
      }

      if (!queueReservation.messageKey.isEmpty()) {
         ModLog.debug(
            "Planning failed for {} x{} because queue reservation reported {}", describe(request.target()), request.amount(), queueReservation.messageKey
         );
         return CraftPlanResult.failure(queueReservation.messageKey, flattenMissing(queueReservation));
      }

      rootRecipe = request.recipe();
      QioInventorySnapshot reservedSnapshot = queueReservation.snapshot.copy();
      long startNanos = System.nanoTime();
      long deadlineNanos = startNanos + this.maxPlanTimeNanos;
      List<StackAmount> estimatedMissing = this.estimateMissingMaterials(reservedSnapshot.copy(), request.target(), request.amount());
      if (!estimatedMissing.isEmpty()) {
         RecipePlanner.PlannerState quick = this.planAttempt(reservedSnapshot, request, true, Math.min(deadlineNanos, System.nanoTime() + 2000000000L));
         if (quick != null) {
            return this.success(request, quick, startNanos, "single-variant despite estimate");
         }

         boolean onlyTargetMissing = estimatedMissing.size() == 1 && estimatedMissing.get(0).stack().equals(request.target());
         String messageKey = onlyTargetMissing && this.findCandidates(request.target()).isEmpty() ? LangKeys.NO_VALID_RECIPE : LangKeys.MISSING_MATERIALS;
         ModLog.debug("Planning failed for {} x{} with missing {}", describe(request.target()), request.amount(), estimatedMissing);
         return CraftPlanResult.failure(messageKey, estimatedMissing);
      } else {
         RecipePlanner.PlannerState planned = this.planAttempt(reservedSnapshot, request, true, deadlineNanos);
         if (planned != null) {
            return this.success(request, planned, startNanos, "single-variant");
         }

         RecipePlanner.PlannerState full = new RecipePlanner.PlannerState(reservedSnapshot.copy());
         full.deadlineNanos = deadlineNanos;
         if (this.produce(full, request.target(), request.amount())) {
            return this.success(request, full, startNanos, "full variant search");
         }

         List<StackAmount> missing = flattenMissing(full);
         String messageKey = full.messageKey.isEmpty() ? LangKeys.UNABLE_TO_PLAN : full.messageKey;
         boolean onlyTargetMissing = missing.size() == 1 && missing.get(0).stack().equals(request.target());
         if (!missing.isEmpty()
            && !onlyTargetMissing
            && (LangKeys.NO_VALID_RECIPE.equals(messageKey) || LangKeys.RECIPE_CYCLE.equals(messageKey) || LangKeys.UNABLE_TO_PLAN.equals(messageKey))) {
            messageKey = LangKeys.MISSING_MATERIALS;
         }

         ModLog.info(
            "Planning failed for {} x{} after {} ms ({}): {}",
            describe(request.target()),
            request.amount(),
            (System.nanoTime() - startNanos) / 1000000L,
            messageKey,
            missing
         );
         return CraftPlanResult.failure(messageKey, missing);
      }
   }

   @Nullable
   private RecipePlanner.PlannerState planAttempt(QioInventorySnapshot snapshot, AutoCraftRequest request, boolean singleVariant, long deadlineNanos) {
      RecipePlanner.PlannerState state = new RecipePlanner.PlannerState(snapshot.copy());
      state.singleVariant = singleVariant;
      state.deadlineNanos = deadlineNanos;
      return this.produce(state, request.target(), request.amount()) ? state : null;
   }

   private CraftPlanResult success(AutoCraftRequest request, RecipePlanner.PlannerState state, long startNanos, String mode) {
      List<CraftStep> condensedSteps = condenseSteps(state.steps);
      ModLog.info(
         "Planned {} x{} in {} ms ({}): {} steps.",
         describe(request.target()),
         request.amount(),
         (System.nanoTime() - startNanos) / 1000000L,
         mode,
         condensedSteps.size()
      );
      return CraftPlanResult.success(new CraftPlan(condensedSteps, flattenIdentity(state.netDeltas)));
   }

   public CraftPlanResult previewPrecheckSnapshotAware(AutoCraftRequest request, QioInventorySnapshot snapshot, List<AutoCraftJob> existingJobs) {
      if (request.amount() <= 0L) {
         return CraftPlanResult.failure(LangKeys.INVALID_AMOUNT, List.of());
      }

      RecipePlanner.PlannerState queueReservation = this.reserveQueue(snapshot, existingJobs);
      if (!queueReservation.messageKey.isEmpty()) {
         return CraftPlanResult.failure(queueReservation.messageKey, flattenMissing(queueReservation));
      }

      if (queueReservation.snapshot.get(request.target()) <= 0L && this.findCandidates(request.target()).isEmpty()) {
         return CraftPlanResult.failure(LangKeys.NO_VALID_RECIPE, List.of(new StackAmount(request.target(), request.amount())));
      }

      if (!this.isPreviewChainSupported(queueReservation.snapshot, request.target(), 0, new LinkedHashSet<>(), new LinkedHashMap<>())) {
         ModLog.debug("Preview precheck could not prove support for {} x{}, but planning will continue.", describe(request.target()), request.amount());
      }

      return null;
   }

   public List<StackAmount> estimateSnapshotAwareMissingMaterials(AutoCraftRequest request, QioInventorySnapshot snapshot, List<AutoCraftJob> existingJobs) {
      if (request.amount() <= 0L) {
         return List.of();
      }

      RecipePlanner.PlannerState queueReservation = this.reserveQueue(snapshot, existingJobs);
      return !queueReservation.messageKey.isEmpty()
         ? flattenMissing(queueReservation)
         : this.estimateMissingMaterials(queueReservation.snapshot.copy(), request.target(), request.amount());
   }

   private static List<Ingredient> ingredients(Recipe<?> recipe) {
      if (recipe instanceof ShapedRecipe shaped) {
         return shaped.getIngredients().stream().map(slot -> slot.orElse(null)).toList();
      }
      return recipe.placementInfo().ingredients();
   }

   public static ItemStack resultOf(Recipe<?> recipe) {
      for (var display : recipe.display()) {
         if (display.result() instanceof SlotDisplay.ItemStackSlotDisplay fixed) return fixed.stack().create();
      }
      return ItemStack.EMPTY;
   }

   public static boolean supportsAutoCrafting(Recipe<?> recipe) {
      return recipe instanceof StonecutterRecipe ? true : recipe instanceof CraftingRecipe craftingRecipe && !craftingRecipe.isSpecial();
   }

   public static boolean isStonecutting(Recipe<?> recipe) {
      return recipe instanceof StonecutterRecipe;
   }

   private RecipePlanner.PlannerState reserveQueue(QioInventorySnapshot snapshot, List<AutoCraftJob> existingJobs) {
      if (existingJobs != null && !existingJobs.isEmpty()) {
         RecipePlanner.PlannerState reservationState = new RecipePlanner.PlannerState(snapshot);

         for (AutoCraftJob job : existingJobs) {
            rootRecipe = job == null ? "" : job.recipe();
            if (job != null
               && !job.state().isTerminal()
               && job.requestedAmount() > 0L
               && !this.produce(reservationState, job.targetItem(), job.requestedAmount())) {
               ModLog.debug("Unable to reserve queued job {} x{} while planning against the queue", describe(job.targetItem()), job.requestedAmount());
               return reservationState;
            }
         }

         return reservationState;
      } else {
         return new RecipePlanner.PlannerState(snapshot);
      }
   }

   private List<StackAmount> estimateMissingMaterials(QioInventorySnapshot snapshot, ItemIdentity target, long amount) {
      RecipePlanner.PlannerState state = new RecipePlanner.PlannerState(snapshot);
      state.relaxedMissing = true;
      state.operationsRemaining = Integer.MAX_VALUE;
      state.deadlineNanos = System.nanoTime() + Math.min(this.maxPlanTimeNanos, 10000000000L);
      this.produce(state, target, amount);
      return flattenMissing(state);
   }

   private boolean produce(RecipePlanner.PlannerState state, ItemIdentity target, long amount) {
      if (amount <= 0L) {
         return true;
      }

      String structuralFailure = this.structuralFailureCache.get(RecipePlanner.ProductionQuery.of(target, amount));
      if (structuralFailure != null) {
         state.recordMissing(RecipePlanner.MissingStackKey.of(target), amount);
         if (state.relaxedMissing) {
            return this.supplyMissingForEstimate(state, target, amount);
         }

         state.messageKey = structuralFailure;
         return false;
      } else {
         if (!state.trySpendBudget(target)) {
            return false;
         }

         if (state.relaxedMissing && System.nanoTime() > state.deadlineNanos) {
            state.recordMissing(RecipePlanner.MissingStackKey.of(target), amount);
            return this.supplyMissingForEstimate(state, target, amount);
         }

         if (!state.recursionStack.add(target)) {
            ModLog.debug("Detected recipe cycle while resolving {} x{}", describe(target), amount);
            if (!state.relaxedMissing) {
               state.messageKey = LangKeys.RECIPE_CYCLE;
               state.recordMissing(RecipePlanner.MissingStackKey.of(target), amount);
            }

            return false;
         } else {
            try {
               List<RecipeHolder<? extends Recipe<?>>> candidates = this.findCandidates(target);
               if (state.recursionStack.size() == 1 && !rootRecipe.isEmpty()) {
                  candidates = candidates.stream().filter(h -> h.id().identifier().toString().equals(rootRecipe)).toList();
               }
               ModLog.debug("Resolving {} x{} with {} candidate recipes", describe(target), amount, candidates.size());
               if (candidates.isEmpty()) {
                  if (state.relaxedMissing) {
                     state.recordMissing(RecipePlanner.MissingStackKey.of(target), amount);
                     return this.supplyMissingForEstimate(state, target, amount);
                  } else {
                     state.messageKey = LangKeys.NO_VALID_RECIPE;
                     state.recordMissing(RecipePlanner.MissingStackKey.of(target), amount);
                     if (state.recursionStack.size() != 1 || rootRecipe.isEmpty()) this.structuralFailureCache.put(RecipePlanner.ProductionQuery.of(target, amount), LangKeys.NO_VALID_RECIPE);
                     return false;
                  }
               } else {
                  RecipePlanner.PlannerState bestSuccess = null;
                  RecipePlanner.PlannerState bestFailure = null;

                  for (RecipeHolder<? extends Recipe<?>> holder : candidates) {
                     RecipePlanner.PlannerState candidate = state.copy();
                     if (this.craftRecipe(candidate, holder, target, amount)) {
                        if (!state.relaxedMissing) {
                           state.absorb(candidate);
                           return true;
                        }

                        if (bestSuccess == null || candidate.totalMissing() < bestSuccess.totalMissing()) {
                           bestSuccess = candidate;
                        }
                     } else if (bestFailure == null || candidate.totalMissing() < bestFailure.totalMissing()) {
                        bestFailure = candidate;
                     }
                  }

                  if (bestSuccess != null) {
                     state.absorb(bestSuccess);
                     return true;
                  }

                  if (!state.relaxedMissing) {
                     if (bestFailure != null) {
                        state.absorb(bestFailure);
                     }

                     if (state.messageKey.isEmpty()) {
                        state.messageKey = state.missing.isEmpty() ? LangKeys.UNABLE_TO_PLAN : LangKeys.MISSING_MATERIALS;
                     }

                     return false;
                  } else {
                     if (bestFailure != null && bestFailure.totalMissing() > state.totalMissing()) {
                        state.absorb(bestFailure);
                     } else {
                        state.recordMissing(RecipePlanner.MissingStackKey.of(target), amount);
                     }

                     return this.supplyMissingForEstimate(state, target, amount);
                  }
               }
            } finally {
               state.recursionStack.remove(target);
            }
         }
      }
   }

   private boolean craftRecipe(RecipePlanner.PlannerState state, RecipeHolder<? extends Recipe<?>> holder, ItemIdentity target, long amount) {
      if (!state.trySpendBudget(target)) {
         return false;
      }

      ItemIdentity previousCraftingFor = state.craftingFor;
      state.craftingFor = target;

      try {
         return this.craftRecipeInternal(state, holder, target, amount);
      } finally {
         state.craftingFor = previousCraftingFor;
      }
   }

   private boolean craftRecipeInternal(RecipePlanner.PlannerState state, RecipeHolder<? extends Recipe<?>> holder, ItemIdentity target, long amount) {
      Recipe<?> recipe = holder.value();
      Identifier recipeId = holder.id().identifier();
      ItemStack resultStack = RecipePlanner.resultOf(recipe);
      if (resultStack.isEmpty()) {
         state.messageKey = LangKeys.UNABLE_TO_PLAN;
         state.recordMissing(RecipePlanner.MissingStackKey.of(target), amount);
         return false;
      }

      long craftCount = Math.max(1L, ceilDiv(amount, resultStack.getCount()));
      ModLog.debug("Trying recipe {} for {} x{} -> {} crafts", recipeId, describe(target), amount, craftCount);
      DummyCraftingContainer grid = new DummyCraftingContainer();
      List<PlannedIngredientChoice> ingredientSelections = new ArrayList<>();
      Map<ItemIdentity, Long> pendingIngredients = new LinkedHashMap<>();
      if (!this.resolveIngredients(state, recipe, ingredients(recipe), 0, craftCount, ingredientSelections, grid, pendingIngredients)) {
         ModLog.debug("Recipe {} could not satisfy ingredients for {}", recipeId, describe(target));
         return false;
      }

      ItemStack assembled;
      List<ItemStack> remainingItems;
      if (recipe instanceof CraftingRecipe craftingRecipe) {
         CraftingInput craftingInput = grid.asCraftInput();
         if (!craftingRecipe.matches(craftingInput, this.level)) {
            ModLog.debug("Recipe {} did not match the resolved virtual grid for {}", recipeId, describe(target));
            state.messageKey = LangKeys.UNABLE_TO_PLAN;
            state.recordMissing(RecipePlanner.MissingStackKey.of(target), amount);
            return false;
         }

         if (!this.fulfillPendingIngredients(state, pendingIngredients)) {
            ModLog.debug("Recipe {} could not produce deferred ingredients for {}", recipeId, describe(target));
            return false;
         }

         assembled = craftingRecipe.assemble(craftingInput);
         remainingItems = craftingRecipe.getRemainingItems(craftingInput);
      } else {
         if (!(recipe instanceof StonecutterRecipe stonecutterRecipe)) {
            state.messageKey = LangKeys.UNABLE_TO_PLAN;
            state.recordMissing(RecipePlanner.MissingStackKey.of(target), amount);
            return false;
         }

         SingleRecipeInput singleInput = new SingleRecipeInput(grid.getItem(0));
         if (!stonecutterRecipe.matches(singleInput, this.level)) {
            ModLog.debug("Stonecutter recipe {} did not match the resolved input for {}", recipeId, describe(target));
            state.messageKey = LangKeys.UNABLE_TO_PLAN;
            state.recordMissing(RecipePlanner.MissingStackKey.of(target), amount);
            return false;
         }

         if (!this.fulfillPendingIngredients(state, pendingIngredients)) {
            ModLog.debug("Stonecutter recipe {} could not produce deferred ingredients for {}", recipeId, describe(target));
            return false;
         }

         assembled = stonecutterRecipe.assemble(singleInput);
         remainingItems = List.of();
      }

      if (assembled.isEmpty()) {
         state.messageKey = LangKeys.UNABLE_TO_PLAN;
         state.recordMissing(RecipePlanner.MissingStackKey.of(target), amount);
         return false;
      }

      ItemIdentity output = ItemIdentity.of(assembled);
      long totalOutput = assembled.getCount() * craftCount;
      if (!state.snapshot.insert(output, totalOutput)) {
         state.messageKey = LangKeys.EXECUTION_FAILED;
         state.recordMissing(RecipePlanner.MissingStackKey.of(output), totalOutput);
         return false;
      }

      state.recordNet(output, totalOutput);
      Map<ItemIdentity, Long> remaining = new LinkedHashMap<>();

      for (ItemStack remainingStack : remainingItems) {
         if (!remainingStack.isEmpty()) {
            ItemIdentity remainingIdentity = ItemIdentity.of(remainingStack);
            long remainingAmount = remainingStack.getCount() * craftCount;
            if (!state.snapshot.insert(remainingIdentity, remainingAmount)) {
               state.messageKey = LangKeys.EXECUTION_FAILED;
               state.recordMissing(RecipePlanner.MissingStackKey.of(remainingIdentity), remainingAmount);
               return false;
            }

            state.recordNet(remainingIdentity, remainingAmount);
            remaining.merge(remainingIdentity, remainingAmount, Long::sum);
         }
      }

      state.steps.add(new CraftStep(recipeId, output, assembled.getCount(), craftCount, List.copyOf(ingredientSelections), flattenIdentity(remaining)));
      ModLog.debug("Recipe {} accepted for {} x{} producing {}", recipeId, describe(target), amount, totalOutput);
      return true;
   }

   private boolean resolveIngredients(
      RecipePlanner.PlannerState state,
      Recipe<?> recipe,
      List<Ingredient> ingredients,
      int slotIndex,
      long craftCount,
      List<PlannedIngredientChoice> selections,
      DummyCraftingContainer grid,
      Map<ItemIdentity, Long> pendingIngredients
   ) {
      if (slotIndex < ingredients.size() && slotIndex < 9) {
         Ingredient ingredient = ingredients.get(slotIndex);
         if (ingredient == null) {
            return this.resolveIngredients(state, recipe, ingredients, slotIndex + 1, craftCount, selections, grid, pendingIngredients);
         }

         int gridSlot = gridSlotFor(recipe, slotIndex);
         List<ItemIdentity> rawOptions = this.prioritizedIngredientIdentities(state.snapshot, ingredient, 24);
         if (rawOptions.isEmpty()) {
            state.messageKey = LangKeys.NO_RESOLVABLE_VARIANT;
            return false;
         }

         ResolvableIngredient resolvableIngredient = this.buildResolvableIngredient(state, rawOptions, slotIndex, craftCount);
         if ((state.relaxedMissing || state.singleVariant) && resolvableIngredient.options().size() > 1) {
            resolvableIngredient = new ResolvableIngredient(
               slotIndex, resolvableIngredient.perCraftAmount(), false, List.of(this.estimateVariant(resolvableIngredient.options()))
            );
         }

         if (resolvableIngredient.options().isEmpty()) {
            for (StackAmount candidateMissing : visibleVariantMissing(ingredient, rawOptions, craftCount * resolvableIngredient.perCraftAmount())) {
               state.recordMissing(RecipePlanner.MissingStackKey.of(candidateMissing), candidateMissing.amount());
            }

            state.messageKey = state.missing.isEmpty() ? LangKeys.NO_RESOLVABLE_VARIANT : LangKeys.MISSING_MATERIALS;
            return false;
         } else if (!resolvableIngredient.hasAlternatives() && resolvableIngredient.options().size() == 1) {
            IngredientOption option = resolvableIngredient.options().get(0);
            if (!state.trySpendBudget(option.item())) {
               return false;
            }

            if (!this.reserveOrDefer(state, pendingIngredients, option.item(), craftCount)) {
               if (state.messageKey.isEmpty()) {
                  state.messageKey = LangKeys.MISSING_MATERIALS;
               }

               return false;
            } else {
               selections.add(
                  new PlannedIngredientChoice(
                     gridSlot, option.item(), resolvableIngredient.perCraftAmount(), craftCount * resolvableIngredient.perCraftAmount(), false
                  )
               );
               grid.setItem(gridSlot, option.item().toStack((int)resolvableIngredient.perCraftAmount()));
               if (this.resolveIngredients(state, recipe, ingredients, slotIndex + 1, craftCount, selections, grid, pendingIngredients)) {
                  ModLog.debug(
                     "Ingredient slot {} (grid {}) resolved directly as {} (stock={}, depth={})",
                     slotIndex,
                     gridSlot,
                     describe(option.item()),
                     option.directAvailable(),
                     option.craftDepth()
                  );
                  return true;
               } else {
                  return false;
               }
            }
         } else {
            RecipePlanner.PlannerState bestSuccess = null;
            List<PlannedIngredientChoice> bestSelections = null;
            Map<ItemIdentity, Long> bestPendingIngredients = null;
            DummyCraftingContainer bestGrid = null;
            RecipePlanner.PlannerState bestFailure = null;

            for (IngredientOption option : resolvableIngredient.options()) {
               if (!state.trySpendBudget(option.item())) {
                  return false;
               }

               RecipePlanner.PlannerState candidate = state.copy();
               Map<ItemIdentity, Long> nextPendingIngredients = new LinkedHashMap<>(pendingIngredients);
               if (!this.consumeOrProduce(candidate, option.item(), craftCount)) {
                  if (bestFailure == null || candidate.totalMissing() < bestFailure.totalMissing()) {
                     bestFailure = candidate;
                  }
               } else {
                  List<PlannedIngredientChoice> nextSelections = new ArrayList<>(selections);
                  nextSelections.add(
                     new PlannedIngredientChoice(
                        gridSlot,
                        option.item(),
                        resolvableIngredient.perCraftAmount(),
                        craftCount * resolvableIngredient.perCraftAmount(),
                        resolvableIngredient.hasAlternatives()
                     )
                  );
                  DummyCraftingContainer nextGrid = copyGrid(grid);
                  nextGrid.setItem(gridSlot, option.item().toStack((int)resolvableIngredient.perCraftAmount()));
                  if (this.resolveIngredients(candidate, recipe, ingredients, slotIndex + 1, craftCount, nextSelections, nextGrid, nextPendingIngredients)) {
                     if (!state.relaxedMissing) {
                        state.absorb(candidate);
                        selections.clear();
                        selections.addAll(nextSelections);
                        pendingIngredients.clear();
                        pendingIngredients.putAll(nextPendingIngredients);
                        copyGridContents(nextGrid, grid);
                        ModLog.debug(
                           "Ingredient slot {} (grid {}) resolved as {} (stock={}, depth={})",
                           slotIndex,
                           gridSlot,
                           describe(option.item()),
                           option.directAvailable(),
                           option.craftDepth()
                        );
                        return true;
                     }

                     if (bestSuccess == null || candidate.totalMissing() < bestSuccess.totalMissing()) {
                        bestSuccess = candidate;
                        bestSelections = nextSelections;
                        bestPendingIngredients = nextPendingIngredients;
                        bestGrid = nextGrid;
                     }
                  } else if (bestFailure == null || candidate.totalMissing() < bestFailure.totalMissing()) {
                     bestFailure = candidate;
                  }
               }
            }

            if (bestSuccess != null) {
               state.absorb(bestSuccess);
               selections.clear();
               selections.addAll(bestSelections);
               pendingIngredients.clear();
               pendingIngredients.putAll(bestPendingIngredients);
               copyGridContents(bestGrid, grid);
               return true;
            }

            if (bestFailure != null) {
               state.absorb(bestFailure);
            } else {
               state.messageKey = resolvableIngredient.hasAlternatives() && state.missing.isEmpty()
                  ? LangKeys.NO_RESOLVABLE_VARIANT
                  : LangKeys.MISSING_MATERIALS;
            }

            if (state.messageKey.isEmpty()) {
               state.messageKey = resolvableIngredient.hasAlternatives() && state.missing.isEmpty()
                  ? LangKeys.NO_RESOLVABLE_VARIANT
                  : LangKeys.MISSING_MATERIALS;
            }

            return false;
         }
      } else {
         return true;
      }
   }

   private static int gridSlotFor(Recipe<?> recipe, int ingredientIndex) {
      if (recipe instanceof ShapedRecipe shapedRecipe) {
         int width = shapedRecipe.getWidth();
         if (width > 0) {
            return ingredientIndex / width * 3 + ingredientIndex % width;
         }
      }

      return ingredientIndex;
   }

   private boolean reserveOrDefer(RecipePlanner.PlannerState state, Map<ItemIdentity, Long> pendingIngredients, ItemIdentity identity, long amount) {
      long removed = state.snapshot.consume(identity, amount);
      long remaining = amount - removed;
      if (removed > 0L) {
         state.recordNet(identity, -removed);
      }

      if (remaining <= 0L) {
         return true;
      } else if (!this.canSatisfyFromStockOrCrafting(state, identity)) {
         state.messageKey = LangKeys.MISSING_MATERIALS;
         state.recordMissing(RecipePlanner.MissingStackKey.of(identity), remaining);
         return state.relaxedMissing;
      } else {
         pendingIngredients.merge(identity, remaining, Long::sum);
         return true;
      }
   }

   private boolean consumeOrProduce(RecipePlanner.PlannerState state, ItemIdentity identity, long amount) {
      long removed = state.snapshot.consume(identity, amount);
      long remaining = amount - removed;
      if (removed > 0L) {
         state.recordNet(identity, -removed);
      }

      if (remaining <= 0L) {
         return true;
      } else if (!this.canSatisfyFromStockOrCrafting(state, identity)) {
         state.messageKey = LangKeys.MISSING_MATERIALS;
         state.recordMissing(RecipePlanner.MissingStackKey.of(identity), remaining);
         return state.relaxedMissing;
      } else {
         ModLog.debug("Need to craft intermediate {} x{}", describe(identity), remaining);
         if (!this.produce(state, identity, remaining)) {
            return false;
         } else {
            long consumedAfterCraft = state.snapshot.consume(identity, remaining);
            if (consumedAfterCraft != remaining) {
               state.messageKey = LangKeys.UNABLE_TO_PLAN;
               state.recordMissing(RecipePlanner.MissingStackKey.of(identity), remaining - consumedAfterCraft);
               return false;
            } else {
               state.recordNet(identity, -remaining);
               return true;
            }
         }
      }
   }

   private boolean fulfillPendingIngredients(RecipePlanner.PlannerState state, Map<ItemIdentity, Long> pendingIngredients) {
      for (Entry<ItemIdentity, Long> entry : pendingIngredients.entrySet()) {
         ItemIdentity identity = entry.getKey();
         long amount = entry.getValue();
         if (amount > 0L) {
            ModLog.debug("Need to craft intermediate {} x{}", describe(identity), amount);
            if (!this.produce(state, identity, amount)) {
               return false;
            }

            long consumedAfterCraft = state.snapshot.consume(identity, amount);
            if (consumedAfterCraft != amount) {
               state.messageKey = LangKeys.UNABLE_TO_PLAN;
               state.recordMissing(RecipePlanner.MissingStackKey.of(identity), amount - consumedAfterCraft);
               return false;
            }

            state.recordNet(identity, -amount);
         }
      }

      return true;
   }

   private List<RecipeHolder<? extends Recipe<?>>> findCandidates(ItemIdentity target) {
      return this.candidateCache.computeIfAbsent(target, this::scanCandidates);
   }

   private boolean canSatisfyFromStockOrCrafting(RecipePlanner.PlannerState state, ItemIdentity identity) {
      if (state.snapshot.get(identity) > 0L) {
         return true;
      } else {
         return this.findCandidates(identity).isEmpty() ? false : !state.relaxedMissing || !this.isBaseMaterial(identity);
      }
   }

   private boolean supplyMissingForEstimate(RecipePlanner.PlannerState state, ItemIdentity target, long amount) {
      state.messageKey = LangKeys.MISSING_MATERIALS;
      state.snapshot.insert(target, amount);
      return true;
   }

   private IngredientOption estimateVariant(List<IngredientOption> options) {
      for (IngredientOption option : options) {
         if (option.hasAnyDirectStock()) {
            return option;
         }
      }

      for (IngredientOption option : options) {
         if (this.findCandidates(option.item()).isEmpty() || this.isBaseMaterial(option.item())) {
            return option;
         }
      }

      return options.get(0);
   }

   private boolean isBaseMaterial(ItemIdentity identity) {
      Boolean cached = this.baseMaterialCache.get(identity);
      if (cached != null) {
         return cached;
      }

      boolean base = true;
      Map<ItemIdentity, Boolean> memo = new LinkedHashMap<>();

      for (RecipeHolder<? extends Recipe<?>> holder : this.findCandidates(identity)) {
         if (!this.recipeDependsOn(holder.value(), identity, new LinkedHashSet<>(), memo)) {
            base = false;
            break;
         }
      }

      this.baseMaterialCache.put(identity, base);
      return base;
   }

   private boolean recipeDependsOn(Recipe<?> recipe, ItemIdentity root, Set<ItemIdentity> visited, Map<ItemIdentity, Boolean> memo) {
      for (Ingredient ingredient : ingredients(recipe)) {
         if (ingredient != null && !ingredient.isEmpty()) {
            boolean allOptionsDepend = true;
            int checked = 0;

            for (ItemIdentity option : this.cachedIngredientOptions(ingredient)) {
               if (!this.dependsOn(option, root, visited, memo)) {
                  allOptionsDepend = false;
                  break;
               }

               if (++checked >= 24) {
                  break;
               }
            }

            if (allOptionsDepend) {
               return true;
            }
         }
      }

      return false;
   }

   private boolean dependsOn(ItemIdentity item, ItemIdentity root, Set<ItemIdentity> visited, Map<ItemIdentity, Boolean> memo) {
      if (item.equals(root)) {
         return true;
      }

      Boolean cached = memo.get(item);
      if (cached != null) {
         return cached;
      }

      List<RecipeHolder<? extends Recipe<?>>> candidates = this.findCandidates(item);
      if (!candidates.isEmpty() && visited.add(item)) {
         try {
            boolean depends = true;

            for (RecipeHolder<? extends Recipe<?>> holder : candidates) {
               if (!this.recipeDependsOn(holder.value(), root, visited, memo)) {
                  depends = false;
                  break;
               }
            }

            memo.put(item, depends);
            return depends;
         } finally {
            visited.remove(item);
         }
      } else {
         return false;
      }
   }

   private boolean isPreviewChainSupported(
      QioInventorySnapshot snapshot, ItemIdentity target, int depth, Set<ItemIdentity> path, Map<ItemIdentity, Boolean> memo
   ) {
      Boolean cached = memo.get(target);
      if (cached != null) {
         return cached;
      }

      if (snapshot.get(target) > 0L) {
         memo.put(target, true);
         return true;
      }

      if (depth < 7 && path.add(target)) {
         try {
            List<RecipeHolder<? extends Recipe<?>>> candidates = this.findCandidates(target);
            if (candidates.isEmpty()) {
               memo.put(target, false);
               return false;
            }

            for (RecipeHolder<? extends Recipe<?>> holder : candidates) {
               boolean recipeSupported = true;

               for (Ingredient ingredient : ingredients(holder.value())) {
                  if (ingredient != null && !ingredient.isEmpty()) {
                     boolean ingredientSupported = this.ingredientHasDirectStock(snapshot, ingredient);
                     if (!ingredientSupported) {
                        int checked = 0;

                        for (ItemIdentity option : this.prioritizedIngredientIdentities(snapshot, ingredient, 24)) {
                           if (this.isPreviewChainSupported(snapshot, option, depth + 1, path, memo)) {
                              ingredientSupported = true;
                              break;
                           }

                           if (++checked >= 8) {
                              break;
                           }
                        }
                     }

                     if (!ingredientSupported) {
                        recipeSupported = false;
                        break;
                     }
                  }
               }

               if (recipeSupported) {
                  memo.put(target, true);
                  return true;
               }
            }

            memo.put(target, false);
            return false;
         } finally {
            path.remove(target);
         }
      } else {
         memo.put(target, false);
         return false;
      }
   }

   // Prefer a tag variant with an immediately available input, e.g. birch planks
   // when the QIO has birch logs. Full recursive planning remains asynchronous.
   public int supplyRank(ItemIdentity target, mekanism.common.content.qio.QIOFrequency frequency) {
      var recipes = findCandidates(target);
      if (recipes.isEmpty()) return 0;
      for (var holder : recipes) {
         boolean available = true;
         for (var ingredient : ingredients(holder.value())) {
            if (ingredient != null && ingredient.items().noneMatch(item ->
                  frequency.getStored(net.neoforged.neoforge.transfer.item.ItemResource.of(item)) > 0)) {
               available = false;
               break;
            }
         }
         if (available) return 2;
      }
      return 1;
   }

   private List<RecipeHolder<? extends Recipe<?>>> scanCandidates(ItemIdentity target) {
      List<RecipeHolder<? extends Recipe<?>>> matches = new ArrayList<>();

      for (RecipeHolder<? extends Recipe<?>> holder : this.recipeIndex().recipesFor(target.toStack(1).getItem())) {
         ItemStack result = RecipePlanner.resultOf(holder.value());
         if (!result.isEmpty() && ItemIdentity.of(result).equals(target)) {
            matches.add(holder);
         }
      }

      return List.copyOf(matches);
   }

   private RecipePlanner.RecipeIndex recipeIndex() {
      RecipeManager recipeManager = ((net.minecraft.server.level.ServerLevel)this.level).recipeAccess();
      return RECIPE_INDEX_CACHE.computeIfAbsent(recipeManager, ignored -> RecipePlanner.RecipeIndex.build(this.level));
   }

   private ResolvableIngredient buildResolvableIngredient(RecipePlanner.PlannerState state, List<ItemIdentity> optionIdentities, int slotIndex, long craftCount) {
      Map<ItemIdentity, IngredientOption> uniqueOptions = new LinkedHashMap<>();

      for (int i = 0; i < optionIdentities.size(); i++) {
         ItemIdentity identity = optionIdentities.get(i);
         if (state.relaxedMissing || this.canSatisfyFromStockOrCrafting(state, identity)) {
            int directSupportScore = this.estimateDirectSupportScore(identity, state.snapshot);
            uniqueOptions.putIfAbsent(
               identity,
               new IngredientOption(
                  identity, state.snapshot.get(identity), directSupportScore, this.heuristicCraftDepth(state.snapshot, identity, directSupportScore), i
               )
            );
         }
      }

      List<IngredientOption> sorted = IngredientOptionSelector.prioritize(new ArrayList<>(uniqueOptions.values()), craftCount, 24);
      return new ResolvableIngredient(slotIndex, 1L, sorted.size() > 1, sorted);
   }

   static List<StackAmount> visibleVariantMissing(Ingredient ingredient, List<ItemIdentity> options, long amountPerVariant) {
      if (options != null && !options.isEmpty() && amountPerVariant > 0L) {
         String requirementLabel = ingredientRequirementLabel(ingredient);
         if (!requirementLabel.isBlank()) {
            return List.of(new StackAmount(options.get(0), amountPerVariant, requirementLabel));
         }

         List<StackAmount> missing = new ArrayList<>();

         for (int i = 0; i < options.size() && i < 8; i++) {
            missing.add(new StackAmount(options.get(i), amountPerVariant));
         }

         return List.copyOf(missing);
      } else {
         return List.of();
      }
   }

   private static String ingredientRequirementLabel(Ingredient ingredient) {
      if (ingredient == null) {
         return "";
      }

      if (ingredient.isCustom()) {
         ICustomIngredient custom = ingredient.getCustomIngredient();
         return custom == null ? "" : ingredientRequirementLabel(custom);
      }

      return ingredient.getValues().unwrapKey().map(key -> "#" + key.location()).orElse("");
   }

   private static String ingredientRequirementLabel(ICustomIngredient custom) {
      for (Method method : custom.getClass().getMethods()) {
         if (method.getParameterCount() == 0) {
            String name = method.getName();
            if (name.equals("children") || name.equals("base") || name.equals("ingredient") || name.equals("ingredients")) {
               try {
                  Object result = method.invoke(custom);
                  if (result instanceof Ingredient nested) {
                     return ingredientRequirementLabel(nested);
                  }

                  if (result instanceof List<?> nestedList) {
                     String tag = "";

                     for (Object element : nestedList) {
                        if (!(element instanceof Ingredient nested)) {
                           return "";
                        }

                        String current = ingredientRequirementLabel(nested);
                        if (current.isBlank()) {
                           return "";
                        }

                        if (tag.isBlank()) {
                           tag = current;
                        } else if (!tag.equals(current)) {
                           return "";
                        }
                     }

                     return tag;
                  }
               } catch (ReflectiveOperationException | RuntimeException ignored) {
                  return "";
               }
            }
         }
      }

      return "";
   }

   private List<ItemIdentity> prioritizedIngredientIdentities(QioInventorySnapshot snapshot, Ingredient ingredient, int maxOptions) {
      List<ItemIdentity> options = this.cachedIngredientOptions(ingredient);
      if (options.size() <= 1) {
         return options;
      }

      List<ItemIdentity> directStockOptions = new ArrayList<>();

      for (ItemIdentity option : options) {
         if (snapshot.get(option) > 0L) {
            directStockOptions.add(option);
         }
      }

      if (!directStockOptions.isEmpty()) {
         options = directStockOptions;
      }

      List<IngredientOption> ranked = new ArrayList<>(options.size());

      for (int i = 0; i < options.size(); i++) {
         ItemIdentity identity = options.get(i);
         int directSupportScore = this.estimateDirectSupportScore(identity, snapshot);
         ranked.add(
            new IngredientOption(identity, snapshot.get(identity), directSupportScore, this.heuristicCraftDepth(snapshot, identity, directSupportScore), i)
         );
      }

      return IngredientOptionSelector.prioritize(ranked, 1L, Math.min(maxOptions, ranked.size())).stream().map(IngredientOption::item).toList();
   }

   private List<ItemIdentity> cachedIngredientOptions(Ingredient ingredient) {
      return ingredientOptionsCache.computeIfAbsent(ingredient, key -> key.items()
         .map(ItemStack::new).filter(key::test).map(ItemIdentity::of).distinct().toList());
   }

   private int estimateCraftDepth(ItemIdentity target) {
      Integer cached = this.depthCache.get(target);
      if (cached != null) {
         return cached;
      }

      int depth = this.estimateCraftDepth(target, new LinkedHashSet<>());
      this.depthCache.put(target, depth);
      return depth;
   }

   private int estimateCraftDepth(ItemIdentity target, Set<ItemIdentity> path) {
      Integer cached = this.depthCache.get(target);
      if (cached != null) {
         return cached;
      }

      if (!path.add(target)) {
         return 10000;
      }

      try {
         List<RecipeHolder<? extends Recipe<?>>> candidates = this.findCandidates(target);
         if (candidates.isEmpty()) {
            return 0;
         }

         if (path.size() > 12) {
            return 9999;
         }

         int best = 10000;

         for (RecipeHolder<? extends Recipe<?>> holder : candidates) {
            int recipeDepth = 1;
            boolean validRecipe = true;

            for (Ingredient ingredient : ingredients(holder.value())) {
               if (ingredient != null && !ingredient.isEmpty()) {
                  int ingredientDepth = this.estimateIngredientDepth(ingredient, path);
                  if (ingredientDepth == 10000) {
                     validRecipe = false;
                     break;
                  }

                  recipeDepth = Math.max(recipeDepth, ingredientDepth + 1);
               }
            }

            if (validRecipe) {
               best = Math.min(best, recipeDepth);
            }
         }

         int depth = best == 10000 ? 0 : best;
         this.depthCache.put(target, depth);
         return depth;
      } finally {
         path.remove(target);
      }
   }

   private int estimateDirectSupportScore(ItemIdentity target, QioInventorySnapshot snapshot) {
      return this.estimateDirectSupportScore(target, snapshot, new LinkedHashSet<>());
   }

   private int estimateDirectSupportScore(ItemIdentity target, QioInventorySnapshot snapshot, Set<ItemIdentity> path) {
      if (!path.add(target)) {
         return 0;
      }

      try {
         int best = 0;

         for (RecipeHolder<? extends Recipe<?>> candidate : this.findCandidates(target)) {
            int recipeScore = 0;

            for (Ingredient ingredient : ingredients(candidate.value())) {
               if (ingredient != null && !ingredient.isEmpty() && this.ingredientHasDirectStock(snapshot, ingredient)) {
                  recipeScore++;
               }
            }

            best = Math.max(best, recipeScore);
         }

         return best;
      } finally {
         path.remove(target);
      }
   }

   private boolean ingredientHasDirectStock(QioInventorySnapshot snapshot, Ingredient ingredient) {
      for (ItemIdentity option : this.cachedIngredientOptions(ingredient)) {
         if (snapshot.get(option) > 0L) {
            return true;
         }
      }

      return false;
   }

   private int estimateIngredientDepth(Ingredient ingredient, Set<ItemIdentity> path) {
      int ingredientDepth = 10000;
      boolean foundCraftableOption = false;
      boolean foundLeafOption = false;
      int checked = 0;

      for (ItemIdentity option : this.cachedIngredientOptions(ingredient)) {
         if (this.findCandidates(option).isEmpty()) {
            foundLeafOption = true;
         } else {
            foundCraftableOption = true;
            ingredientDepth = Math.min(ingredientDepth, this.estimateCraftDepth(option, path));
            if (++checked >= 24) {
               break;
            }
         }
      }

      if (foundCraftableOption) {
         return ingredientDepth;
      } else {
         return foundLeafOption ? 0 : ingredientDepth;
      }
   }

   private int heuristicCraftDepth(QioInventorySnapshot snapshot, ItemIdentity identity, int directSupportScore) {
      if (snapshot.get(identity) > 0L) {
         return 0;
      } else if (directSupportScore > 0) {
         return 1;
      } else {
         return this.findCandidates(identity).isEmpty() ? 10000 : Math.min(9999, this.estimateCraftDepth(identity) + 2);
      }
   }

   private static DummyCraftingContainer copyGrid(DummyCraftingContainer source) {
      DummyCraftingContainer copy = new DummyCraftingContainer();
      copyGridContents(source, copy);
      return copy;
   }

   private static void copyGridContents(DummyCraftingContainer source, DummyCraftingContainer target) {
      for (int i = 0; i < 9; i++) {
         target.setItem(i, source.getItem(i).copy());
      }
   }

   private static List<CraftStep> condenseSteps(List<CraftStep> steps) {
      if (steps.isEmpty()) {
         return List.of();
      }

      Map<RecipePlanner.CraftStepKey, CraftStep> condensed = new LinkedHashMap<>();

      for (CraftStep step : steps) {
         RecipePlanner.CraftStepKey key = RecipePlanner.CraftStepKey.of(step);
         CraftStep existing = condensed.get(key);
         if (existing == null) {
            condensed.put(key, step);
         } else {
            condensed.put(
               key,
               new CraftStep(
                  existing.recipeId(),
                  existing.output(),
                  existing.outputPerCraft(),
                  existing.craftCount() + step.craftCount(),
                  existing.ingredients(),
                  existing.remainingItems()
               )
            );
         }
      }

      return List.copyOf(condensed.values());
   }

   private static List<StackAmount> flattenMissing(RecipePlanner.PlannerState state) {
      return state.missing
         .entrySet()
         .stream()
         .filter(entry -> entry.getValue() != 0L)
         .map(entry -> entry.getKey().toStackAmount(entry.getValue(), state.neededFor.getOrDefault(entry.getKey(), Set.of())))
         .toList();
   }

   private static List<StackAmount> flattenIdentity(Map<ItemIdentity, Long> map) {
      return map.entrySet().stream().filter(entry -> entry.getValue() != 0L).map(entry -> new StackAmount(entry.getKey(), entry.getValue())).toList();
   }

   private static long ceilDiv(long dividend, long divisor) {
      return (dividend + divisor - 1L) / divisor;
   }

   private static String describe(ItemIdentity identity) {
      return identity.toStack(1).getHoverName().getString() + " [" + identity.itemId() + "]";
   }

   private static long planningTimeBudgetNanos(int maxPlanOperations) {
      long scaled = 12000000L + maxPlanOperations * 4000L;
      return Math.min(35000000L, scaled);
   }

   private record CraftStepKey(
      Identifier recipeId, ItemIdentity output, int outputPerCraft, List<PlannedIngredientChoice> ingredients, List<StackAmount> remainingItems
   ) {
      private static RecipePlanner.CraftStepKey of(CraftStep step) {
         return new RecipePlanner.CraftStepKey(step.recipeId(), step.output(), step.outputPerCraft(), step.ingredients(), step.remainingItems());
      }
   }


   private record MissingStackKey(ItemIdentity stack, String displayName) {
      private static RecipePlanner.MissingStackKey of(ItemIdentity stack) {
         return new RecipePlanner.MissingStackKey(stack, "");
      }

      private static RecipePlanner.MissingStackKey of(StackAmount stackAmount) {
         return new RecipePlanner.MissingStackKey(stackAmount.stack(), stackAmount.displayName());
      }

      private StackAmount toStackAmount(long amount, Set<ItemIdentity> neededFor) {
         return new StackAmount(this.stack, amount, this.displayName, List.copyOf(neededFor));
      }
   }

   private final class PlannerState {
      private QioInventorySnapshot snapshot;
      private List<CraftStep> steps;
      private Map<RecipePlanner.MissingStackKey, Long> missing;
      private Map<ItemIdentity, Long> netDeltas;
      private Set<ItemIdentity> recursionStack;
      private String messageKey;
      private int operationsRemaining;
      private long deadlineNanos;
      private boolean budgetExceededLogged;
      private boolean relaxedMissing;
      private boolean singleVariant;
      private Map<RecipePlanner.MissingStackKey, Set<ItemIdentity>> neededFor;
      @Nullable
      private ItemIdentity craftingFor;

      private PlannerState(QioInventorySnapshot snapshot) {
         this.snapshot = snapshot;
         this.steps = new ArrayList<>();
         this.missing = new LinkedHashMap<>();
         this.neededFor = new LinkedHashMap<>();
         this.craftingFor = null;
         this.netDeltas = new LinkedHashMap<>();
         this.recursionStack = new LinkedHashSet<>();
         this.messageKey = "";
         this.operationsRemaining = RecipePlanner.this.maxPlanOperations;
         this.deadlineNanos = System.nanoTime() + RecipePlanner.this.maxPlanTimeNanos;
         this.budgetExceededLogged = false;
         this.relaxedMissing = false;
         this.singleVariant = false;
      }

      private RecipePlanner.PlannerState copy() {
         RecipePlanner.PlannerState copy = RecipePlanner.this.new PlannerState(this.snapshot.copy());
         copy.steps = new ArrayList<>(this.steps);
         copy.missing = new LinkedHashMap<>(this.missing);
         copy.neededFor = new LinkedHashMap<>();

         for (Entry<RecipePlanner.MissingStackKey, Set<ItemIdentity>> entry : this.neededFor.entrySet()) {
            copy.neededFor.put(entry.getKey(), new LinkedHashSet<>(entry.getValue()));
         }

         copy.craftingFor = this.craftingFor;
         copy.netDeltas = new LinkedHashMap<>(this.netDeltas);
         copy.recursionStack = new LinkedHashSet<>(this.recursionStack);
         copy.messageKey = this.messageKey;
         copy.operationsRemaining = this.operationsRemaining;
         copy.deadlineNanos = this.deadlineNanos;
         copy.budgetExceededLogged = this.budgetExceededLogged;
         copy.relaxedMissing = this.relaxedMissing;
         copy.singleVariant = this.singleVariant;
         return copy;
      }

      private void absorb(RecipePlanner.PlannerState other) {
         this.snapshot = other.snapshot;
         this.steps = other.steps;
         this.missing = other.missing;
         this.neededFor = other.neededFor;
         this.craftingFor = other.craftingFor;
         this.netDeltas = other.netDeltas;
         this.recursionStack = other.recursionStack;
         this.messageKey = other.messageKey;
         this.operationsRemaining = other.operationsRemaining;
         this.deadlineNanos = other.deadlineNanos;
         this.budgetExceededLogged = other.budgetExceededLogged;
         this.relaxedMissing = other.relaxedMissing;
         this.singleVariant = other.singleVariant;
      }

      private void recordMissing(RecipePlanner.MissingStackKey key, long amount) {
         this.missing.merge(key, amount, Long::sum);
         if (this.craftingFor != null && !this.craftingFor.equals(key.stack())) {
            Set<ItemIdentity> consumers = this.neededFor.computeIfAbsent(key, ignored -> new LinkedHashSet<>());
            if (consumers.size() < 6) {
               consumers.add(this.craftingFor);
            }
         }
      }

      private void recordNet(ItemIdentity identity, long delta) {
         if (delta != 0L) {
            this.netDeltas.merge(identity, delta, Long::sum);
         }
      }

      private long totalMissing() {
         long total = 0L;

         for (long amount : this.missing.values()) {
            total += amount;
         }

         return total;
      }

      private boolean trySpendBudget(ItemIdentity currentTarget) {
         if (this.relaxedMissing) {
            return true;
         } else if (System.nanoTime() > this.deadlineNanos) {
            return this.failBudget(currentTarget, "time");
         } else {
            return this.operationsRemaining-- > 0 ? true : this.failBudget(currentTarget, "operation");
         }
      }

      private boolean failBudget(ItemIdentity currentTarget, String budgetType) {
         if (this.messageKey.isEmpty()) {
            this.messageKey = LangKeys.PLANNER_OVER_BUDGET;
         }

         this.recordMissing(RecipePlanner.MissingStackKey.of(currentTarget), 1L);
         if (!this.budgetExceededLogged) {
            this.budgetExceededLogged = true;
            ModLog.warn("Planner aborted while resolving {} because it exceeded the {} budget.", RecipePlanner.describe(currentTarget), budgetType);
         }

         return false;
      }
   }

   private record ProductionQuery(ItemIdentity item, long amountBucket) {
      private static RecipePlanner.ProductionQuery of(ItemIdentity item, long amount) {
         return new RecipePlanner.ProductionQuery(item, bucketAmount(amount));
      }

      private static long bucketAmount(long amount) {
         if (amount <= 1L) {
            return 1L;
         }

         long bucket = 1L;

         while (bucket < amount && bucket < 4611686018427387903L) {
            bucket <<= 1;
         }

         return bucket;
      }
   }

   private record RecipeIndex(Map<Item, List<RecipeHolder<? extends Recipe<?>>>> byOutputItem) {
      private static RecipePlanner.RecipeIndex build(Level level) {
         Map<Item, List<RecipeHolder<? extends Recipe<?>>>> byOutputItem = new LinkedHashMap<>();
         List<RecipeHolder<? extends Recipe<?>>> holders = new ArrayList<>();
         holders.addAll(((net.minecraft.server.level.ServerLevel)level).recipeAccess().recipeMap().byType(RecipeType.STONECUTTING));
         holders.addAll(((net.minecraft.server.level.ServerLevel)level).recipeAccess().recipeMap().byType(RecipeType.CRAFTING));

         for (RecipeHolder<? extends Recipe<?>> holder : holders) {
            Recipe<?> recipe = holder.value();
            if (RecipePlanner.supportsAutoCrafting(recipe)) {
               ItemStack result = RecipePlanner.resultOf(recipe);
               if (!result.isEmpty()) {
                  byOutputItem.computeIfAbsent(result.getItem(), ignored -> new ArrayList<>()).add(holder);
               }
            }
         }

         byOutputItem.replaceAll((ignored, recipes) -> List.copyOf(recipes));
         return new RecipePlanner.RecipeIndex(Map.copyOf(byOutputItem));
      }

      private List<RecipeHolder<? extends Recipe<?>>> recipesFor(Item item) {
         return this.byOutputItem.getOrDefault(item, List.of());
      }
   }
}
