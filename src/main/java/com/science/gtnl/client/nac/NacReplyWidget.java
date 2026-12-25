package com.science.gtnl.client.nac;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.block.Block;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.StatCollector;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidRegistry;

import org.jetbrains.annotations.NotNull;

import com.cleanroommc.modularui.api.drawable.IDrawable;
import com.cleanroommc.modularui.api.widget.Interactable;
import com.cleanroommc.modularui.drawable.Icon;
import com.cleanroommc.modularui.drawable.ItemDrawable;
import com.cleanroommc.modularui.drawable.text.RichText;
import com.cleanroommc.modularui.drawable.text.TextRenderer;
import com.cleanroommc.modularui.utils.Alignment;
import com.cleanroommc.modularui.widgets.RichTextWidget;
import com.science.gtnl.common.nac.NacDisplayTag;

import thaumcraft.api.aspects.Aspect;
import thaumcraft.client.lib.UtilsFX;

public class NacReplyWidget extends RichTextWidget {

    private record Reference(String kind, String name, int amount, IDrawable icon) {}

    private final List<Reference> references = new ArrayList<>();
    private final Map<Integer, IDrawable> icons = new HashMap<>();
    private final StringBuilder source = new StringBuilder();
    private final StringBuilder text = new StringBuilder();
    private int parsed;
    private int visible;
    private int historyEnd;
    private int measuredHeight = 12;
    private boolean finished;
    private boolean scanned;
    private String census;
    private int censusTypes;
    private final List<String> countedBlocks = new ArrayList<>();
    private boolean readExpanded, autoCompacted, commandExpanded;
    private int literalTicks;
    private int lastWidth;
    private boolean layoutDirty = true;
    private final TextRenderer measurement = new TextRenderer();

    public NacReplyWidget() {
        fullWidth();
    }

    public void reference(String encoded) {
        String[] parts = encoded.split("\t", -1);
        if ((parts.length != 5 && parts.length != 6) || references.size() >= 32) return;
        String name = StatCollector.translateToLocal(parts[4]);
        IDrawable icon = null;
        switch (parts[0]) {
            case "item", "block" -> {
                Item item = parts[0].equals("block") ? blockItem(parts[1])
                    : (Item) Item.itemRegistry.getObject(parts[1]);
                if (item != null) {
                    ItemStack stack = new ItemStack(item, 1, Integer.parseInt(parts[2]));
                    if (parts.length == 6) stack.setTagCompound(NacDisplayTag.decode(parts[5]));
                    icon = new ItemDrawable(stack);
                    name = displayName(stack, parts[1]);
                } else if (parts[0].equals("block")) name = blockName(parts[1]);
            }
            case "aspect" -> {
                Aspect aspect = Aspect.getAspect(parts[1]);
                if (aspect != null) icon = (context, x, y, w, h, theme) -> UtilsFX.drawTag(x, y, aspect);
            }
            case "fluid" -> {
                Fluid fluid = FluidRegistry.getFluid(parts[1]);
                if (fluid != null && fluid.getBlock() != null) icon = new ItemDrawable(new ItemStack(fluid.getBlock()));
            }
        }
        references.add(new Reference(parts[0], name, Integer.parseInt(parts[3]), icon));
        layoutDirty = true;
    }

    private static Item blockItem(String id) {
        return Item.getItemFromBlock((Block) Block.blockRegistry.getObject(id));
    }

    private static String blockName(String id) {
        Block block = (Block) Block.blockRegistry.getObject(id);
        return block == null ? id : block.getLocalizedName();
    }

    private static String displayName(ItemStack stack, String fallback) {
        try {
            return stack.getDisplayName();
        } catch (RuntimeException unusableVariant) {
            return fallback;
        }
    }

    public void scanned() {
        scanned = true;
        layoutDirty = true;
    }

    public void census(String encoded) {
        if (encoded.contains("=")) {
            for (String row : encoded.split("\n")) {
                String[] columns = row.split("=", 2);
                if (columns.length != 2 || countedBlocks.size() >= 2048) continue;
                try {
                    int key = Integer.parseInt(columns[0]);
                    Block block = Block.getBlockById(key >>> 16);
                    if (block == null) continue;
                    Item item = Item.getItemFromBlock(block);
                    String id = Block.blockRegistry.getNameForObject(block);
                    String name = item == null ? blockName(id) : displayName(new ItemStack(item, 1, key & 65535), id);
                    countedBlocks.add(name + " ×" + Long.parseLong(columns[1]));
                } catch (NumberFormatException invalid) {
                    continue;
                }
            }
        } else {
            String[] parts = encoded.split("/", 2);
            if (parts.length == 2) {
                censusTypes = Integer.parseInt(parts[0]);
                census = StatCollector.translateToLocalFormatted("gtnl.nac.chat.activity.census", parts[0], parts[1]);
            }
        }
        layoutDirty = true;
    }

    public void autoCompacted() {
        autoCompacted = true;
        layoutDirty = true;
    }

    public void append(String delta) {
        if (source.length() + delta.length() <= 16384) source.append(delta);
    }

    public void finish() {
        finished = true;
    }

    void showHistory() {
        historyEnd = source.length();
    }

    public String visibleText() {
        return text.substring(0, visible);
    }

    @Override
    public void onUpdate() {
        super.onUpdate();
        boolean restoring = parsed < historyEnd;
        int stop = restoring ? Math.min(historyEnd, parsed + 2048) : Math.min(source.length(), parsed + 128);
        while (parsed < stop && text.length() < 24576) {
            char c = source.charAt(parsed);
            if (c == '`') {
                int end = parsed + 1;
                while (end < source.length() && source.charAt(end) == '`') end++;
                if (end == source.length() && !finished) break;
                int count = end - parsed;
                if (literalTicks == 0 || literalTicks == count || count >= literalTicks && literalTicks >= 3)
                    literalTicks = literalTicks == 0 ? count : 0;
                text.append(source, parsed, end);
                parsed = end;
                continue;
            }
            if (c == '\n' && literalTicks < 3) literalTicks = 0;
            if (c == '[' && literalTicks == 0) {
                int end = parsed + 1;
                if (end < source.length() && source.charAt(end) == '@') {
                    end++;
                    while (end < source.length() && end - parsed <= 256
                        && source.charAt(end) != ']'
                        && !Character.isWhitespace(source.charAt(end))) end++;
                    if (end == source.length() && !finished && end - parsed <= 256) break;
                    if (end < source.length() && source.charAt(end) == ']') {
                        String marker = source.substring(parsed + 2, end);
                        int split = marker.lastIndexOf('#');
                        String id = split < 0 ? marker : marker.substring(0, split);
                        int meta = 0;
                        if (split >= 0) {
                            try {
                                meta = Integer.parseInt(marker.substring(split + 1));
                            } catch (NumberFormatException ignored) {
                                meta = -1;
                            }
                        }
                        if (meta >= 0 && meta <= 65535 && !id.isEmpty() && Block.blockRegistry.containsKey(id)) {
                            Item item = blockItem(id);
                            if (item == null) text.append(blockName(id));
                            else {
                                ItemStack stack = new ItemStack(item, 1, meta);
                                icons.put(text.length(), new ItemDrawable(stack));
                                text.append(displayName(stack, id));
                            }
                            parsed = end + 1;
                            continue;
                        }
                    }
                    end = parsed + 1;
                }
                while (end < source.length() && end - parsed <= 2
                    && source.charAt(end) >= '0'
                    && source.charAt(end) <= '9') end++;
                if (end == source.length() && !finished) break;
                if (end > parsed + 1 && end < source.length() && source.charAt(end) == ']') {
                    int index = Integer.parseInt(source.substring(parsed + 1, end)) - 1;
                    if (index >= 0 && index < references.size()) {
                        Reference ref = references.get(index);
                        if (ref.icon != null) icons.put(text.length(), ref.icon);
                        text.append(ref.name);
                        parsed = end + 1;
                        continue;
                    }
                }
            }
            text.append(c);
            parsed++;
        }
        if (visible < text.length()) {
            visible = restoring ? text.length()
                : Math.min(text.length(), visible + Math.max(2, Math.min(32, (text.length() - visible) / 12)));
            if (visible < text.length() && Character.isLowSurrogate(text.charAt(visible))) visible++;
            layoutDirty = true;
        }
        int width = getArea().paddedWidth();
        if (width > 0 && (layoutDirty || width != lastWidth)) {
            lastWidth = width;
            layoutDirty = false;
            RichText rich = (RichText) getRichText();
            rich.clearText();
            build(rich);
            rich.setupRenderer(measurement, 0, 0, width, -1, 0xff43d4d5, false);
            rich.compileAndDraw(measurement, getContext(), true);
            int height = Math.max(12, (int) Math.ceil(measurement.getLastActualHeight()));
            if (height != measuredHeight) {
                measuredHeight = height;
                scheduleResize();
                getParent().scheduleResize();
            }
        }
    }

    private void build(RichText rich) {
        rich.alignment(Alignment.TopLeft)
            .textColor(0xff43d4d5);
        if (scanned) {
            rich.add(new Disclosure("activity.read", readExpanded, () -> readExpanded = !readExpanded))
                .newLine();
        }
        if (scanned && readExpanded) {
            if (census != null) rich.add("§7" + census);
            else if (references.isEmpty())
                rich.add("§7" + StatCollector.translateToLocal("gtnl.nac.chat.activity.empty"));
            for (int i = 0; i < references.size(); i++) {
                Reference ref = references.get(i);
                if (i > 0 || census != null) rich.add(ref.kind.equals("block") ? "  /  " : " · ");
                if (ref.icon != null) rich.add(
                    ref.icon.asIcon()
                        .size(10));
                String amount = switch (ref.kind) {
                    case "block" -> "";
                    case "fluid" -> " " + ref.amount + " mB";
                    case "field" -> " = " + ref.amount;
                    default -> " ×" + ref.amount;
                };
                rich.add("§7" + ref.name + amount);
            }
            rich.newLine();
            for (String count : countedBlocks) rich.add("§7" + count)
                .newLine();
            if (countedBlocks.size() < censusTypes) rich.add(
                "§7" + StatCollector
                    .translateToLocalFormatted("gtnl.nac.chat.activity.remaining", censusTypes - countedBlocks.size()))
                .newLine();
        }
        if (autoCompacted) {
            rich.add(new Disclosure("activity.auto_compact", commandExpanded, () -> commandExpanded = !commandExpanded))
                .newLine();
            if (!commandExpanded) return;
        }
        NacMarkdown.render(rich, visibleText(), Math.max(12, getArea().paddedWidth() - 1), icons);
    }

    private class Disclosure extends Icon implements Interactable {

        private final Runnable toggle;

        private Disclosure(String key, boolean expanded, Runnable toggle) {
            this((expanded ? "▾ " : "▸ ") + StatCollector.translateToLocal("gtnl.nac.chat." + key), toggle);
        }

        private Disclosure(String label, Runnable toggle) {
            super(
                (context, x, y, w, h, theme) -> TextRenderer.getFontRenderer()
                    .drawString(label, x, y, 0xff9ba8bb));
            size(
                TextRenderer.getFontRenderer()
                    .getStringWidth(label),
                10);
            this.toggle = toggle;
        }

        @Override
        public @NotNull Result onMousePressed(int button) {
            if (button != 0) return Result.IGNORE;
            toggle.run();
            layoutDirty = true;
            return Result.SUCCESS;
        }
    }

    @Override
    public int getDefaultHeight() {
        return measuredHeight;
    }

}
