package com.mekacrafter.client;

import com.mekacrafter.common.inventory.MekaCrafterMenu;
import com.mekacrafter.crafting.recipe.RecipePlanner;
import com.mekacrafter.terminal.Terminal.*;
import mekanism.client.gui.GuiMekanism;
import mekanism.common.inventory.container.QIOItemViewerContainer;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.gui.IRecipeLayoutDrawable;
import mezz.jei.api.gui.builder.ITooltipBuilder;
import mezz.jei.api.gui.buttons.*;
import mezz.jei.api.gui.drawable.IDrawable;
import mezz.jei.api.gui.inputs.IJeiUserInput;
import mezz.jei.api.recipe.advanced.IRecipeButtonControllerFactory;
import mezz.jei.api.registration.IAdvancedRegistration;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.crafting.*;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;

@mezz.jei.api.JeiPlugin
public final class JeiPlugin implements IModPlugin {
    @Override public Identifier getPluginUid() { return Identifier.parse("mekacrafter:terminal"); }

    @Override public void registerAdvanced(IAdvancedRegistration registration) {
        registration.addRecipeButtonFactory(new Factory(false));
        registration.addRecipeButtonFactory(new Factory(true));
    }

    private record Factory(boolean fill) implements IRecipeButtonControllerFactory {
        public <T> IIconButtonController createButtonController(IRecipeLayoutDrawable<T> layout) {
            if (!(layout.getRecipe() instanceof RecipeHolder<?> h) || !RecipePlanner.supportsAutoCrafting(h.value())
                || fill && !(h.value() instanceof CraftingRecipe) || RecipePlanner.resultOf(h.value()).isEmpty()) return null;
            return new Control(h,fill);
        }
    }

    private record Control(RecipeHolder<?> recipe, boolean fill) implements IIconButtonController, IDrawable {
        public int getWidth(){return 12;}
        public int getHeight(){return 12;}
        public void draw(GuiGraphicsExtractor g,int x,int y) {
            g.text(Minecraft.getInstance().font,fill?"⇩":"⚙",x+2,y+1,fill?0xff48ffff:0xffffdc58,true);
        }
        public void initState(IButtonState state) { state.setIcon(this); updateState(state); }
        public void updateState(IButtonState state) {
            var p=Minecraft.getInstance().player;
            boolean visible=p!=null && (p.containerMenu instanceof QIOItemViewerContainer ||
                !fill && p.containerMenu instanceof MekaCrafterMenu);
            state.setVisible(visible);
            state.setActive(visible);
        }
        public void getTooltips(ITooltipBuilder tips) {
            tips.add(Component.translatable("mekacrafter.terminal."+(fill?"fillTip":"orderTip")));
        }
        public boolean onPress(IJeiUserInput input) {
            if (input.isSimulate()) return true;
            var mc=Minecraft.getInstance();
            if (mc.player==null || mc.gui.screen()==null) return false;
            var menu=mc.player.containerMenu;
            String id=recipe.id().identifier().toString();
            mc.gui.screen().onClose();
            if (fill && menu instanceof QIOItemViewerContainer) {
                if (mc.gui.screen() instanceof GuiMekanism<?> gui && gui.getMenu()==menu) TerminalWindow.focusGrid(gui);
                ClientPacketDistributor.sendToServer(new Request(menu.containerId,0,Op.FILL,id,1,"",""));
            } else if (mc.gui.screen() instanceof GuiMekanism<?> gui && gui.getMenu()==menu) {
                TerminalWindow.open(gui,id,RecipePlanner.resultOf(recipe.value()));
            }
            return true;
        }
    }
}
