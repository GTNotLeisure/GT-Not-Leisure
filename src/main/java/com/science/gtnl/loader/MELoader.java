package com.science.gtnl.loader;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraftforge.client.MinecraftForgeClient;

import com.science.gtnl.common.block.MentalMathUnitRegistry;
import com.science.gtnl.common.block.blocks.BlockBouncyMentalMathUnit;
import com.science.gtnl.common.block.blocks.tile.TileEntitySuperDualInterface;
import com.science.gtnl.common.block.blocks.tile.TileEntitySuperInterface;
import com.science.gtnl.common.machine.hatch.SuperCraftingInputHatchME;
import com.science.gtnl.common.machine.multiblock.AssemblerMatrix;
import com.science.gtnl.common.me.SuperInterfaceTunnel;
import com.science.gtnl.common.part.PartP2PSuperDualInterface;
import com.science.gtnl.common.part.PartP2PSuperInterface;
import com.science.gtnl.common.part.PartSuperDualInterface;
import com.science.gtnl.common.part.PartSuperInterface;
import com.science.gtnl.utils.enums.GTNLItemList;
import com.science.gtnl.utils.recipes.CraftingUnitHandler;

import appeng.api.AEApi;
import appeng.api.config.TunnelType;
import appeng.api.config.Upgrades;
import appeng.client.render.ItemRenderer;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

public class MELoader implements IContentLoader {

    @Override
    public String name() {
        return "me";
    }

    @Override
    public void preInit() {
        GTNLItemList.ZiLiMentalMathUnit
            .set(new ItemStack(MentalMathUnitRegistry.register("zi_li", 1024, 4, BlockBouncyMentalMathUnit::new)));
        GTNLItemList.MoJinYuMentalMathUnit.set(new ItemStack(MentalMathUnitRegistry.register("mo_jin_yu", 256, 16)));
        GTNLItemList.YiQingMentalMathUnit.set(new ItemStack(MentalMathUnitRegistry.register("yi_qing", 4096, 1)));
    }

    @Override
    public void init() {
        CraftingUnitHandler.register();
    }

    @Override
    public void postInit() {
        var registries = AEApi.instance()
            .registries();
        var attunements = registries.p2pTunnel();
        for (var variant : SuperInterfaceTunnel.VARIANTS) {
            for (var trigger : variant.triggers()) {
                attunements.addNewAttunement(trigger.get(1), TunnelType.ME_INTERFACE);
            }
        }

        var interfaceTerminal = registries.interfaceTerminal();
        interfaceTerminal.register(SuperCraftingInputHatchME.class);
        interfaceTerminal.register(AssemblerMatrix.class);
        interfaceTerminal.register(PartSuperInterface.class);
        interfaceTerminal.register(PartP2PSuperInterface.class);
        interfaceTerminal.register(TileEntitySuperInterface.class);
        interfaceTerminal.register(PartSuperDualInterface.class);
        interfaceTerminal.register(PartP2PSuperDualInterface.class);
        interfaceTerminal.register(TileEntitySuperDualInterface.class);

        for (ItemStack superInterface : new ItemStack[] { GTNLItemList.PartSuperInterface.get(1),
            GTNLItemList.SuperInterface.get(1), GTNLItemList.PartSuperDualInterface.get(1),
            GTNLItemList.SuperDualInterface.get(1), GTNLItemList.PartP2PSuperInterface.get(1),
            GTNLItemList.PartP2PSuperDualInterface.get(1) }) {
            Upgrades.ADVANCED_BLOCKING.registerItem(superInterface, 1);
            Upgrades.CRAFTING.registerItem(superInterface, 1);
            Upgrades.FAKE_CRAFTING.registerItem(superInterface, 1);
            Upgrades.FUZZY.registerItem(superInterface, 1);
            Upgrades.LOCK_CRAFTING.registerItem(superInterface, 1);
        }

        Upgrades.CAPACITY.registerItem(GTNLItemList.PartActiveFormationPlane.get(1), 5);
        Upgrades.FUZZY.registerItem(GTNLItemList.PartActiveFormationPlane.get(1), 1);
        Upgrades.INVERTER.registerItem(GTNLItemList.PartActiveFormationPlane.get(1), 1);

        Upgrades.FUZZY.registerItem(GTNLItemList.PartUniversalStorageBus.get(1), 1);
        Upgrades.ORE_FILTER.registerItem(GTNLItemList.PartUniversalStorageBus.get(1), 1);
        Upgrades.INVERTER.registerItem(GTNLItemList.PartUniversalStorageBus.get(1), 1);
        Upgrades.CAPACITY.registerItem(GTNLItemList.PartUniversalStorageBus.get(1), 5);
        Upgrades.STICKY.registerItem(GTNLItemList.PartUniversalStorageBus.get(1), 1);

        for (ItemStack bus : new ItemStack[] { GTNLItemList.PartUniversalImportBus.get(1),
            GTNLItemList.PartUniversalExportBus.get(1) }) {
            Upgrades.FUZZY.registerItem(bus, 1);
            Upgrades.ORE_FILTER.registerItem(bus, 1);
            Upgrades.REDSTONE.registerItem(bus, 1);
            Upgrades.CAPACITY.registerItem(bus, 2);
            Upgrades.SPEED.registerItem(bus, 4);
            Upgrades.SUPERSPEED.registerItem(bus, 4);
            Upgrades.SUPERLUMINALSPEED.registerItem(bus, 4);
        }
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void clientInit() {
        MinecraftForgeClient
            .registerItemRenderer(Item.getItemFromBlock(BlockLoader.direPatternEncoder), ItemRenderer.INSTANCE);
        MinecraftForgeClient
            .registerItemRenderer(Item.getItemFromBlock(BlockLoader.superInterface), ItemRenderer.INSTANCE);
        MinecraftForgeClient
            .registerItemRenderer(Item.getItemFromBlock(BlockLoader.superDualInterface), ItemRenderer.INSTANCE);
    }
}
