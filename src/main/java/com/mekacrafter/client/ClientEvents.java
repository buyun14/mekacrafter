package com.mekacrafter.client;

import com.mekacrafter.client.screen.MekaCrafterScreen;
import com.mekacrafter.compat.mekanism.client.CraftableItemCatalog;
import mekanism.client.gui.GuiMekanism;
import mekanism.client.gui.element.button.TranslationButton;
import mekanism.client.gui.element.scroll.GuiSlotScroll;
import mekanism.client.gui.qio.GuiQIOItemViewer;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.LoggingOut;
import net.neoforged.neoforge.client.event.ScreenEvent;

public final class ClientEvents {
    @SubscribeEvent
    public void init(ScreenEvent.Init.Post event) {
        if (event.getScreen() instanceof GuiMekanism<?> gui &&
            (gui instanceof GuiQIOItemViewer<?> || gui instanceof MekaCrafterScreen)) {
            event.addListener(new TranslationButton(gui, gui.getImageWidth(), 92, 28, 18,
                () -> "mekacrafter.terminal.open", (el,x,y) -> {
                    TerminalWindow.open(gui,"",ItemStack.EMPTY);
                    return true;
                }));
            TerminalWindow.restore(gui);
        }
    }

    @SubscribeEvent
    public void quickOrder(ScreenEvent.MouseButtonPressed.Pre event) {
        if (event.getButton()!=0 || !Minecraft.getInstance().hasAltDown() ||
            !(event.getScreen() instanceof GuiQIOItemViewer<?> gui) ||
            gui.getWindowHovering(event.getMouseX(),event.getMouseY())!=null) return;
        for (var child : gui.children()) {
            if (child instanceof GuiSlotScroll slots && slots.isMouseOver(event.getMouseX(),event.getMouseY())
                && slots.getIngredient(event.getMouseX(),event.getMouseY()).orElse(null) instanceof ItemStack stack) {
                String id=CraftableItemCatalog.recipe(stack);
                if (!id.isEmpty()) {
                    event.setCanceled(true);
                    TerminalWindow.open(gui,id,stack);
                }
                return;
            }
        }
    }

    @SubscribeEvent
    public void recipes(net.neoforged.neoforge.client.event.RecipesReceivedEvent event) {
        CraftableItemCatalog.rebuild(event.getRecipeMap());
    }

    @SubscribeEvent
    public void onClientLogout(LoggingOut event) {
        MachineClientState.clear();
        Pinyin.clear();
        CraftableItemCatalog.rebuild(net.minecraft.world.item.crafting.RecipeMap.EMPTY);
    }
}
