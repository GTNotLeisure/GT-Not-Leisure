package com.science.gtnl.client.wireless;

import java.util.Objects;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.MovingObjectPosition;
import net.minecraftforge.client.event.RenderGameOverlayEvent;

import org.jetbrains.annotations.Nullable;
import org.lwjgl.opengl.GL11;

import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.drawable.ItemDrawable;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.screen.ModularScreen;
import com.cleanroommc.modularui.screen.viewport.ModularGuiContext;
import com.cleanroommc.modularui.theme.WidgetThemeEntry;
import com.cleanroommc.modularui.utils.Alignment;
import com.cleanroommc.modularui.widget.Widget;
import com.cleanroommc.modularui.widgets.TextWidget;
import com.cleanroommc.modularui.widgets.layout.Flow;
import com.gtnewhorizon.gtnhlib.eventbus.EventBusSubscriber;
import com.gtnllib.gui.theme.ae2.AE2Look;
import com.gtnllib.gui.theme.ae2.AE2PanelPainter;
import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.common.gui.ScreenThemes;
import com.science.gtnl.common.item.items.ItemMERoutingTerminal;
import com.science.gtnl.common.packet.WirelessAimPacket;
import com.science.gtnl.common.wireless.WirelessAim;
import com.science.gtnl.common.wireless.WirelessAim.Link;
import com.science.gtnl.common.wireless.WirelessAim.Report;
import com.science.gtnl.common.wireless.WirelessCardBinding;
import com.science.gtnl.common.wireless.WirelessChannelManager;
import com.science.gtnl.common.wireless.WirelessChannelManager.Address;

import appeng.api.networking.IGridHost;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
@EventBusSubscriber(side = Side.CLIENT)
public class WirelessAimHud {

    private static final int REFRESH_TICKS = 10, HIDDEN_MOUSE = -10_000;
    private static final int RIGHT_OF_CROSSHAIR = 14, ABOVE_CROSSHAIR = 24, PAD = 6, HEAD = 21, NARROWEST = 96,
        WIDEST = 220;
    private static final int TITLE = 24, LINE = 12, RULE = 5, FOOT = 2, SIGN_ROOM = WirelessCardSkin.SIGN + 3;

    private static Address target;
    private static ItemStack device;
    private static Report report;
    private static int sequence, firstSequence, sinceRequest;
    private static boolean pending;
    private static ModularScreen screen;
    private static String theme;
    private static int screenWidth, screenHeight;

    private WirelessAimHud() {}

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getMinecraft();
        Address aimed = aimed(mc);
        if (aimed == null) {
            if (target != null) forget();
            return;
        }
        if (!aimed.equals(target)) {
            forget();
            target = aimed;
            firstSequence = sequence + 1;
            device = device(mc);
            pending = true;
        }
        sinceRequest++;
        if (sinceRequest < (pending ? WirelessAim.COOLDOWN_TICKS + 1 : REFRESH_TICKS)) return;
        pending = false;
        sinceRequest = 0;
        ScienceNotLeisure.network.sendToServer(new WirelessAimPacket.Request(++sequence, target));
    }

    private static @Nullable Address aimed(Minecraft mc) {
        if (mc.thePlayer == null || mc.theWorld == null || mc.currentScreen != null) return null;
        ItemStack held = mc.thePlayer.getCurrentEquippedItem();
        if (held == null || !(held.getItem() instanceof ItemMERoutingTerminal)
            || WirelessCardBinding.read(held.getTagCompound()) == null) return null;
        MovingObjectPosition hit = mc.objectMouseOver;
        if (hit == null || hit.typeOfHit != MovingObjectPosition.MovingObjectType.BLOCK) return null;
        TileEntity tile = mc.theWorld.getTileEntity(hit.blockX, hit.blockY, hit.blockZ);
        if (!(tile instanceof IGridHost) || WirelessChannelManager.isSupportedController(tile)) return null;
        return ItemMERoutingTerminal.selectTarget(
            mc.theWorld,
            hit.blockX,
            hit.blockY,
            hit.blockZ,
            hit.sideHit,
            (float) hit.hitVec.xCoord - hit.blockX,
            (float) hit.hitVec.yCoord - hit.blockY,
            (float) hit.hitVec.zCoord - hit.blockZ);
    }

    private static @Nullable ItemStack device(Minecraft mc) {
        MovingObjectPosition hit = mc.objectMouseOver;
        return mc.theWorld.getBlock(hit.blockX, hit.blockY, hit.blockZ)
            .getPickBlock(hit, mc.theWorld, hit.blockX, hit.blockY, hit.blockZ, mc.thePlayer);
    }

    private static void forget() {
        target = null;
        device = null;
        report = null;
        screen = null;
    }

    public static void receive(int answered, Report next) {
        if (target == null || answered < firstSequence || next.equals(report)) return;
        report = next;
        screen = null;
    }

    @SubscribeEvent
    public static void overlay(RenderGameOverlayEvent.Post event) {
        if (event.type != RenderGameOverlayEvent.ElementType.ALL || report == null || report.link() == Link.NONE)
            return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.currentScreen != null || mc.gameSettings.hideGUI || mc.gameSettings.showDebugInfo || device == null)
            return;
        String chosen = ScreenThemes.wirelessCard();
        int width = event.resolution.getScaledWidth(), height = event.resolution.getScaledHeight();
        if (screen == null || width != screenWidth || height != screenHeight || !Objects.equals(chosen, theme)) {
            theme = chosen;
            screenWidth = width;
            screenHeight = height;
            screen = new ModularScreen(ScienceNotLeisure.MODID, panel()).useTheme(theme);
            screen.constructOverlay(new GuiScreen());
            screen.onResize(width, height);
        }
        draw(event.partialTicks);
    }

    private static void draw(float partialTicks) {
        screen.getContext()
            .updateState(HIDDEN_MOUSE, HIDDEN_MOUSE, partialTicks);
        // A screen leaves lighting, depth and blending set for the GUI that normally follows it, not for the HUD.
        GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
        GL11.glPushMatrix();
        try {
            GL11.glColor4f(1, 1, 1, 1);
            screen.drawScreen();
            screen.drawForeground();
        } finally {
            GL11.glPopMatrix();
            GL11.glPopAttrib();
        }
    }

    private static @Nullable WirelessCardStatus status() {
        return switch (report.link()) {
            case LINKED -> WirelessCardStatus.of(report.state());
            case OTHER -> WirelessCardStatus.CONFLICT;
            case UNAVAILABLE -> WirelessCardStatus.WAITING;
            default -> null;
        };
    }

    private static String state(@Nullable WirelessCardStatus status) {
        return switch (report.link()) {
            case LINKED -> status == WirelessCardStatus.ONLINE ? WirelessCardGui.tr("aim.linked") : status.label();
            case OTHER -> WirelessCardGui.tr("aim.other");
            case CONTROLLED -> WirelessCardGui.tr("aim.controlled");
            case UNSUPPORTED -> WirelessCardGui.tr("aim.unsupported");
            case UNAVAILABLE -> WirelessCardGui.tr("aim.unavailable");
            default -> WirelessCardGui.tr("aim.free");
        };
    }

    private static String action() {
        return switch (report.link()) {
            case LINKED -> WirelessCardGui.tr("aim.unlink");
            case FREE -> WirelessCardGui.tr("aim.link");
            default -> "";
        };
    }

    private static ModularPanel panel() {
        WirelessCardSkin skin = WirelessCardSkin.of(AE2Look.ofTheme(theme));
        WirelessCardStatus status = status();
        String name = report.name()
            .isEmpty() ? device.getDisplayName() : report.name(), state = state(status), action = action();
        int words = Math.max(skin.width(action), skin.width(state) + (status == null ? 0 : SIGN_ROOM));
        int inner = Math.max(NARROWEST, HEAD + Math.max(words, Math.min(skin.width(name), WIDEST)) + 2 * PAD) - 2 * PAD;
        int height = 2 * PAD + TITLE + (action.isEmpty() ? 0 : RULE + LINE) + FOOT;
        int left = Math.min(screenWidth / 2 + RIGHT_OF_CROSSHAIR, screenWidth - inner - 2 * PAD);
        Flow condition = Flow.row()
            .widthRel(1f)
            .height(LINE)
            .childIf(status != null, () -> new Sign(status))
            .child(text(state, status == null ? skin.panelSub : skin.panelInk(status)));
        ModularPanel panel = new ModularPanel(WirelessCardGui.NAME + "_aim");
        panel.background(AE2PanelPainter.panelBackground(panel, 0, 0))
            .disableThemeBackground(true)
            .disableHoverThemeBackground(true)
            .pos(left, screenHeight / 2 - ABOVE_CROSSHAIR)
            .size(inner + 2 * PAD, height);
        Flow content = Flow.column()
            .pos(PAD, PAD)
            .size(inner, height - 2 * PAD)
            .crossAxisAlignment(Alignment.CrossAxis.START)
            .child(
                Flow.row()
                    .widthRel(1f)
                    .height(TITLE)
                    .childPadding(HEAD - WirelessCardSkin.ITEM)
                    .child(
                        new ItemDrawable(device).asWidget()
                            .size(WirelessCardSkin.ITEM))
                    .child(
                        Flow.column()
                            .expanded()
                            .heightRel(1f)
                            .crossAxisAlignment(Alignment.CrossAxis.START)
                            .child(text(skin.trim(name, inner - HEAD), skin.panelText))
                            .child(condition)));
        if (!action.isEmpty()) content.child(
            new Rule().widthRel(1f)
                .height(RULE))
            .child(text(action, skin.panelSub).marginLeft(HEAD));
        return panel.child(content);
    }

    private static TextWidget<?> text(String text, int color) {
        return IKey.str(text)
            .asWidget()
            .color(color)
            .shadow(false)
            .textAlign(Alignment.CenterLeft)
            .height(LINE);
    }

    private static class Sign extends Widget<Sign> {

        private final WirelessCardStatus status;

        private Sign(WirelessCardStatus status) {
            this.status = status;
            size(SIGN_ROOM, LINE);
        }

        @Override
        public void draw(ModularGuiContext context, WidgetThemeEntry<?> widgetTheme) {
            WirelessCardSkin.of(this)
                .panelSign(status, 0, 2, true);
        }
    }

    private static class Rule extends Widget<Rule> {

        @Override
        public void draw(ModularGuiContext context, WidgetThemeEntry<?> widgetTheme) {
            WirelessCardSkin.of(this)
                .separator(0, 1, getArea().width);
        }
    }
}
