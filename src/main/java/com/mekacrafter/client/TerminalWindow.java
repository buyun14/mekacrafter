package com.mekacrafter.client;

import com.mekacrafter.compat.mekanism.client.CraftableItemCatalog;
import com.mekacrafter.terminal.Terminal.*;
import java.io.IOException;
import java.nio.file.Files;
import java.util.*;
import mekanism.client.gui.GuiMekanism;
import mekanism.client.gui.element.button.*;
import mekanism.client.gui.element.scroll.*;
import mekanism.client.gui.element.text.*;
import mekanism.client.gui.element.window.*;
import mekanism.client.render.IFancyFontRenderer.TextAlignment;
import mekanism.common.inventory.ISlotClickHandler.IScrollableSlot;
import mekanism.common.inventory.container.SelectedWindowData.WindowType;
import mekanism.common.util.text.InputValidator;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;
import net.neoforged.neoforge.transfer.item.ItemResource;

public final class TerminalWindow extends GuiWindow {
    private static final int W=210, H=228;
    private static final String PREFIX="mekacrafter.terminal.";
    private static int sequence;
    private static String lastSearch="";
    private static final java.nio.file.Path FAVORITES=FMLPaths.CONFIGDIR.get().resolve("mekacrafter-favorites.txt");
    private static final Set<String> stars=new LinkedHashSet<>();
    static {
        try { if (Files.isRegularFile(FAVORITES)) stars.addAll(Files.readAllLines(FAVORITES)); }
        catch (IOException ex) { com.mojang.logging.LogUtils.getLogger().warn("Cannot load favorites",ex); }
    }

    private record Slot(ItemResource itemType,UUID itemUUID) implements IScrollableSlot {
        public String getModID(){return getRegistryName().getNamespace();}
        public long count(){return 1;}
    }
    private static final java.nio.file.Path PINNED=FMLPaths.CONFIGDIR.get().resolve("mekacrafter-terminal.pinned");

    static void restore(GuiMekanism<?> gui) {
        if (Files.exists(PINNED) && find(gui)==null) open(gui,"",ItemStack.EMPTY);
    }

    @Override public void togglePinned() {
        super.togglePinned();
        try {
            if (isPinned()) Files.writeString(PINNED,"");
            else Files.deleteIfExists(PINNED);
        } catch (IOException ex) { com.mojang.logging.LogUtils.getLogger().warn("Cannot save pin",ex); }
    }

    private GuiMekanism<?> host;
    private final GuiSlotScroll catalog;
    private boolean pressedCatalog;
    private final GuiTextField search, amount;
    private final GuiTextScrollList details;
    private final TranslationButton confirm, mode, pin;
    private List<IScrollableSlot> slots=List.of();
    private List<Row> rows=List.of();
    private String recipe="", machine="";
    private Component label=tr("select");
    private int delay, age, serial, page;
    private boolean favorites, lockRecipe;
    private static Component tr(String key){ return Component.translatable(PREFIX+key); }

    public static void open(GuiMekanism<?> gui, String id, ItemStack stack) {
        var old = find(gui);
        if (old!=null && id.isEmpty()) { old.close(); return; }
        if (old==null) {
            int maxX=Minecraft.getInstance().getWindow().getGuiScaledWidth()-gui.getLeftPos()-W;
            int maxY=Minecraft.getInstance().getWindow().getGuiScaledHeight()-gui.getTopPos()-H;
            old=new TerminalWindow(gui,Math.min(gui.getImageWidth()+3,maxX),Math.min(0,maxY));
            gui.addWindow(old);
        }
        if (!id.isEmpty()) old.choose(id,stack,false,true);
    }

    private static TerminalWindow find(GuiMekanism<?> gui) {
        for (var w:gui.getWindows()) if (w instanceof TerminalWindow t) return t;
        return null;
    }

    public static void receive(Reply reply) {
        if (!(Minecraft.getInstance().gui.screen() instanceof GuiMekanism<?> gui) || gui.getMenu().containerId!=reply.menu()) return;
        var w=find(gui);
        if (w==null || reply.serial()!=w.serial) return;
        if (reply.op()==Op.LIST) {
            var filtered=reply.rows().stream().filter(row -> row.id().isEmpty() || switch(w.page) {
                case 1 -> row.id().startsWith("j");
                case 2 -> row.id().startsWith("h");
                case 3 -> row.id().startsWith("m");
                case 4 -> row.id().startsWith("r");
                default -> false;
            }).toList();
            w.show(filtered);
        } else w.show(reply.rows());
    }

    private TerminalWindow(GuiMekanism<?> gui,int x,int y) {
        super(gui,x,y,W,H,WindowType.UNSPECIFIED);
        host=gui;
        if (isPinned()!=Files.exists(PINNED)) super.togglePinned();
        interactionStrategy=InteractionStrategy.ALL;
        addChild(new GuiPinButton(gui,relativeX+16,relativeY+6,this));
        x=relativeX; y=relativeY;
        search=addChild(new GuiTextField(gui,this,x+6,y+19,118,13));
        search.setBackground(BackgroundType.DIGITAL).setMaxLength(64);
        if (gui instanceof mekanism.client.gui.qio.GuiQIOItemViewer<?>) {
            for (var child : gui.children()) if (child instanceof GuiTextField field) {
                lastSearch=field.getText();
                break;
            }
        }
        search.setText(lastSearch);
        search.setResponder(text -> {lastSearch=text; refresh();});
        pin=button(126,19,25,"stars",() -> { favorites=!favorites; refresh(); });
        mode=button(153,19,51,"catalog",() -> {
            page=(page+1)%5;
            modeChanged();
        });
        catalog=addChild(new GuiSlotScroll(gui,x+6,y+35,10,3,()->slots,(provider,button,shift,held)->{
            var slot=provider.get();
            if (slot==null || !pressedCatalog) return;
            pressedCatalog=false;
            var stack=slot.itemType().toStack();
            String id=CraftableItemCatalog.recipe(stack);
            if (Minecraft.getInstance().hasControlDown()) {
                if (!stars.remove(id)) stars.add(id);
                try { Files.write(FAVORITES,stars); }
                catch(IOException ex) { com.mojang.logging.LogUtils.getLogger().warn("Cannot save favorites",ex); }
                refresh();
            } else choose(id,stack,shift,false);
        }));
        amount=addChild(new GuiTextField(gui,this,x+6,y+104,46,13));
        amount.setBackground(BackgroundType.DIGITAL).setInputValidator(InputValidator.DIGIT);
        amount.setMaxLength(7);
        amount.setText("1");
        amount.setResponder(v -> changed());
        amount.setEnterHandler(field -> order());
        int left=54;
        for (int value:new int[]{1,8,64,256}) {
            button(left,104,26,"catalog",()->amount.setText(""+value)).setMessage(Component.literal(""+value));
            left+=27;
        }
        button(162,104,42,"preview",()->{page=0; modeChanged();});
        details=addChild(new GuiTextScrollList(gui,x+6,y+120,198,68));
        confirm=button(6,191,62,"order",this::action);
        button(70,191,65,"stock",()->{if(!recipe.isEmpty()) request(Op.STOCK,"");});
        button(137,191,67,"resume",this::resume).active=gui instanceof mekanism.client.gui.qio.GuiQIOItemViewer<?>;
        button(6,207,96,"auto",()->{machine="";page=0;modeChanged();});
        button(104,207,100,"machines",()->{page=3;modeChanged();});
        refresh();
        modeChanged();
    }

    @Override public boolean mouseClicked(net.minecraft.client.input.MouseButtonEvent event, boolean twice) {
        pressedCatalog=catalog.isMouseOver(event.x(),event.y());
        return super.mouseClicked(event,twice);
    }

    @Override public boolean keyPressed(net.minecraft.client.input.KeyEvent event) {
        if (event.key()=='F' && Minecraft.getInstance().hasControlDown()) {
            host.setFocused(this);
            setFocused(search);
            return true;
        }
        return super.keyPressed(event);
    }

    @Override public boolean mouseScrolled(double x,double y,double dx,double dy) {
        if (amount.isMouseOver(x,y) && dy!=0) {
            int n;
            try { n=Integer.parseInt(amount.getText()); } catch (NumberFormatException ex) { n=1; }
            int step=Minecraft.getInstance().hasShiftDown()?64:1;
            amount.setText(Integer.toString(Math.clamp(n+(dy>0?step:-step),1,9999999)));
            return true;
        }
        return super.mouseScrolled(x,y,dx,dy);
    }

    static void focusGrid(GuiMekanism<?> gui) {
        var terminal=find(gui);
        if (terminal!=null) terminal.close();
        for (var w:gui.getWindows()) if (w instanceof GuiCraftingWindow grid) {
            grid.onFocused();
            return;
        }
        for (var child:gui.children()) {
            if (child instanceof mekanism.client.gui.element.tab.window.GuiCraftingWindowTab tab && tab.active) {
                tab.onClick(new net.minecraft.client.input.MouseButtonEvent(tab.getX(),tab.getY(),
                    new net.minecraft.client.input.MouseButtonInfo(0,0)),false);
                return;
            }
        }
    }

    private void resume() {
        focusGrid(host);
        request(Op.RESUME,"");
    }

    private TranslationButton button(int x,int y,int width,String key,Runnable action) {
        return addChild(new TranslationButton(host,relativeX+x,relativeY+y,width,14,()->PREFIX+key,(el,mx,my)->{
            action.run(); return true;
        }));
    }

    private void refresh() {
        List<IScrollableSlot> list=new ArrayList<>();
        for (var stack:CraftableItemCatalog.filtered(search.getText())) {
            var id=CraftableItemCatalog.recipe(stack);
            if (!favorites || stars.contains(id)) list.add(new Slot(ItemResource.of(stack),UUID.nameUUIDFromBytes(id.getBytes(java.nio.charset.StandardCharsets.UTF_8))));
        }
        slots=List.copyOf(list);
        pin.setMessage(Component.literal(favorites?"★":"☆"));
    }

    private void choose(String id,ItemStack stack,boolean group,boolean locked) {
        lockRecipe=locked;
        recipe=id;
        label=stack.getHoverName();
        amount.setText(group?""+stack.getMaxStackSize():"1");
        page=0;
        modeChanged();
    }

    private void changed() {
        if (page==0 && !recipe.isEmpty()) {
            serial=++sequence;
            delay=6;
            show(List.of(new Row("",tr("checking"))));
        }
    }

    private void show(List<Row> value) {
        int i=details.getSelection();
        if (i>=0 && (i>=value.size() || i>=rows.size() || !rows.get(i).id().equals(value.get(i).id()))) details.clearSelection();
        rows=value;
        details.setText(rows.stream().map(row->row.label().getString()).toList());
    }

    private void modeChanged() {
        mode.setMessage(tr(new String[]{"catalog","jobs","history","machines","rules"}[page]));
        confirm.setMessage(tr(new String[]{"order","cancel","history","select","remove"}[page]));
        confirm.active=page!=2;
        details.clearSelection();
        show(List.of());
        delay=0;
        if(page!=0) request(Op.LIST,""); else changed();
    }

    private void action() {
        if(page==0) {order();return;}
        int index=details.getSelection();
        if(index<0 || index>=rows.size()) return;
        var id=rows.get(index).id();
        if(id.startsWith("j")) request(Op.CANCEL,id.substring(1));
        if(id.startsWith("m")) {machine=id.substring(1);page=0;modeChanged();}
        if (id.startsWith("r")) {
            int separator=id.indexOf('|');
            if (separator<2) return;
            serial=++sequence;
            ClientPacketDistributor.sendToServer(new Request(host.getMenu().containerId,serial,Op.REMOVE,
                id.substring(separator+1),1,id.substring(1,separator),""));
        }
    }

    private void order() { if(page==0 && !recipe.isEmpty()) request(Op.ORDER,""); }

    private void request(Op op,String job) {
        int n=1;
        if (op==Op.LIST) n=page;
        if(op==Op.ORDER || op==Op.PREVIEW || op==Op.STOCK) {
            try {n=Integer.parseInt(amount.getText());} catch(NumberFormatException e){n=0;}
            if(n<1){show(List.of(new Row("",Component.translatable("mekacrafter.message.invalid_amount"))));return;}
        }
        serial=++sequence;
        delay=0;
        ClientPacketDistributor.sendToServer(new Request(host.getMenu().containerId,serial,op,recipe,n,machine,(!lockRecipe && (op==Op.ORDER || op==Op.PREVIEW))?"auto":job));
    }

    @Override public void tick() {
        super.tick();
        if (gui() instanceof GuiMekanism<?> current) host=current;
        if(delay>0 && --delay==0) request(Op.PREVIEW,"");
        if(++age%20==0 && page!=0) request(Op.LIST,"");
    }

    @Override public void renderForeground(GuiGraphicsExtractor g,int x,int y,float partial) {
        super.renderForeground(g,x,y,partial);
        drawTitleText(g,tr("title"),5);
        drawScaledScrollingString(g,label,6,92,TextAlignment.LEFT,titleTextColor(),198,0,false,.86F);
    }
}
