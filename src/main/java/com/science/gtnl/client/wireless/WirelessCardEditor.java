package com.science.gtnl.client.wireless;

import org.jetbrains.annotations.NotNull;
import org.lwjgl.input.Keyboard;

import com.cleanroommc.modularui.api.GuiAxis;
import com.cleanroommc.modularui.widgets.layout.Flow;
import com.gtnllib.gui.theme.ae2.AE2Icon;
import com.gtnllib.gui.widget.IconButton;
import com.gtnllib.gui.widget.SearchInputWidget;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
public class WirelessCardEditor extends Flow {

    private static final int HEIGHT = 18, FIELD = 16, KEY = 17, PATIENCE = 2;

    private final WirelessCardController controller;
    private final Input input = new Input();
    private String text = "";
    private boolean takeFocus;
    private int left = -1, top = -1, wide = -1, unplaced;

    public WirelessCardEditor(WirelessCardController controller) {
        super(GuiAxis.X);
        this.controller = controller;
        height(HEIGHT);
        childPadding(1);
        child(
            input.expanded()
                .height(FIELD));
        child(key(AE2Icon.CHECKMARK, "confirm", this::finish));
        child(key(AE2Icon.CLOSE, "cancel", controller::cancelEdit));
        setEnabled(false);
    }

    private static IconButton key(AE2Icon icon, String key, Runnable action) {
        return new IconButton(() -> icon, action).size(WirelessCardSkin.KEY_WIDTH, KEY)
            .tooltipBuilder(lines -> lines.addLine(WirelessCardGui.tr(key)));
    }

    public void start(String name) {
        text = name;
        takeFocus = true;
        unplaced = 0;
    }

    public void place(int x, int y, int width) {
        unplaced = 0;
        if (!isEnabled()) setEnabled(true);
        if (left == x && top == y && wide == width) return;
        left = x;
        top = y;
        wide = width;
        pos(x, y);
        width(width);
        scheduleResize();
    }

    private void finish() {
        controller.finishEdit(text);
    }

    @Override
    public void onUpdate() {
        super.onUpdate();
        if (!controller.editing()) {
            if (isEnabled()) hide();
            return;
        }
        if (unplaced++ > PATIENCE) {
            controller.cancelEdit();
            hide();
        } else if (takeFocus && isEnabled()) {
            takeFocus = false;
            getContext().focus(input);
        }
    }

    private void hide() {
        setEnabled(false);
        if (input.isFocused()) getContext().removeFocus();
    }

    private class Input extends SearchInputWidget {

        private Input() {
            super(WirelessCardGui.tr("rename.hint"), () -> text, value -> text = value);
            setMaxLength(WirelessCardController.MAX_NAME);
            onSubmit(WirelessCardEditor.this::finish);
        }

        @Override
        public @NotNull Result onKeyPressed(char character, int key) {
            if (key != Keyboard.KEY_ESCAPE || !isFocused()) return super.onKeyPressed(character, key);
            controller.cancelEdit();
            return Result.SUCCESS;
        }
    }
}
