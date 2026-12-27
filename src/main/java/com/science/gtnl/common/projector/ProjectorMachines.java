package com.science.gtnl.common.projector;

import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;

import com.google.common.primitives.Ints;
import com.gtnewhorizon.structurelib.alignment.IAlignment;
import com.gtnewhorizon.structurelib.alignment.constructable.IConstructable;
import com.gtnewhorizon.structurelib.alignment.enumerable.ExtendedFacing;
import com.gtnewhorizon.structurelib.alignment.enumerable.Flip;
import com.gtnewhorizon.structurelib.alignment.enumerable.Rotation;
import com.science.gtnl.common.machine.hatch.DebugEnergyHatch;
import com.science.gtnl.common.machine.multiMachineBase.SteamMultiMachineBase;
import com.science.gtnl.common.machine.multiblock.structuralReconstructionPlan.LargeSolidifier;
import com.science.gtnl.common.machine.multiblock.wireless.PhaseChangeCube;

import goodgenerator.blocks.tileEntity.AntimatterForge;
import goodgenerator.blocks.tileEntity.AntimatterOutputHatch;
import gregtech.api.GregTechAPI;
import gregtech.api.enums.GTValues;
import gregtech.api.enums.HatchElement;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.interfaces.tileentity.RecipeMapWorkable;
import gregtech.api.metatileentity.implementations.MTEHatch;
import gregtech.api.metatileentity.implementations.MTEHatchEnergyDebug;
import gregtech.api.metatileentity.implementations.MTEHatchInputBusDebug;
import gregtech.api.metatileentity.implementations.MTEHatchInputDebug;
import gregtech.api.metatileentity.implementations.MTETieredMachineBlock;
import gregtech.common.tileentities.machines.IDualInputHatch;
import gregtech.common.tileentities.machines.MTEHatchPatternProvider;
import gregtech.common.tileentities.machines.multi.MTEIndustrialChisel;
import gregtech.common.tileentities.machines.multi.MTEIndustrialExtruder;
import gregtech.common.tileentities.machines.multi.MTELargeMolecularAssembler;
import gregtech.common.tileentities.machines.multi.purification.MTEHatchLensHousing;
import gregtech.common.tileentities.machines.multi.purification.MTEPurificationUnitUVTreatment;
import gtPlusPlus.xmod.gregtech.api.metatileentity.implementations.MTEHatchChiselBus;
import gtPlusPlus.xmod.gregtech.api.metatileentity.implementations.MTEHatchExtrusion;
import gtPlusPlus.xmod.gregtech.api.metatileentity.implementations.MTEHatchSolidifier;
import gtPlusPlus.xmod.gregtech.api.metatileentity.implementations.MTEHatchSteamBusInput;
import gtPlusPlus.xmod.gregtech.api.metatileentity.implementations.MTEHatchSteamBusOutput;
import gtPlusPlus.xmod.gregtech.api.metatileentity.implementations.MTEHatchTurbineProvider;
import gtPlusPlus.xmod.gregtech.api.metatileentity.implementations.base.MTEHatchCustomFluidBaseDebug;
import gtPlusPlus.xmod.gregtech.api.metatileentity.implementations.base.MTESteamMultiBlockBase;
import gtPlusPlus.xmod.gregtech.common.tileentities.machines.multi.processing.MTEIndustrialChiselLegacy;
import gtPlusPlus.xmod.gregtech.common.tileentities.machines.multi.production.turbines.MTELargerTurbineBaseLegacy;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import kubatech.tileentity.gregtech.hatch.MTEHatchElectrode;
import kubatech.tileentity.gregtech.multiblock.MTEIndustrialArcFurnace;
import tectech.thing.metaTileEntity.hatch.MTEHatchCreativeData;
import tectech.thing.metaTileEntity.hatch.MTEHatchCreativeUncertainty;
import tectech.thing.metaTileEntity.hatch.MTEHatchDebugDataAccess;

public class ProjectorMachines {

    private static final HatchElement[] KINDS = HatchElement.values();

    private record HatchInfo(HatchElement kind, int depth, int tier, String series, boolean creative,
        boolean special) {}

    private record Owner(Class<? extends IMetaTileEntity> hatch, List<Class<? extends IMetaTileEntity>> machines) {}

    // GT's own blacklists match the exact class only and miss the chisel, turbine and antimatter hatches.
    private static final Owner[] OWNERS = {
        owner(MTEHatchSteamBusInput.class, MTESteamMultiBlockBase.class, SteamMultiMachineBase.class),
        owner(MTEHatchSteamBusOutput.class, MTESteamMultiBlockBase.class, SteamMultiMachineBase.class),
        owner(MTEHatchExtrusion.class, MTEIndustrialExtruder.class),
        owner(MTEHatchPatternProvider.class, MTELargeMolecularAssembler.class),
        owner(MTEHatchChiselBus.class, MTEIndustrialChisel.class, MTEIndustrialChiselLegacy.class),
        owner(MTEHatchTurbineProvider.class, MTELargerTurbineBaseLegacy.class),
        owner(AntimatterOutputHatch.class, AntimatterForge.class),
        owner(MTEHatchElectrode.class, MTEIndustrialArcFurnace.class),
        owner(MTEHatchLensHousing.class, MTEPurificationUnitUVTreatment.class),
        owner(MTEHatchSolidifier.class, LargeSolidifier.class, PhaseChangeCube.class) };
    private static final Class<?>[] CREATIVE = { MTEHatchInputDebug.class, MTEHatchInputBusDebug.class,
        MTEHatchEnergyDebug.class, MTEHatchCustomFluidBaseDebug.class, DebugEnergyHatch.class,
        MTEHatchCreativeData.class, MTEHatchCreativeUncertainty.class, MTEHatchDebugDataAccess.class };
    private static final String OWN_PACKAGE = "com.science.gtnl.";
    private static final Int2ObjectOpenHashMap<int[]> PROBES = new Int2ObjectOpenHashMap<>();
    private static int[] supported;
    private static volatile HatchInfo[] catalog;
    private static int[] hatches;
    private static Map<String, HatchElement> kindsByKey;

    private ProjectorMachines() {}

    @SafeVarargs
    private static Owner owner(Class<? extends IMetaTileEntity> hatch, Class<? extends IMetaTileEntity>... machines) {
        return new Owner(hatch, Arrays.asList(machines));
    }

    public static boolean allowedAt(int id, List<String> spotKinds, IMetaTileEntity machine) {
        IMetaTileEntity prototype = prototype(id);
        HatchInfo info = hatchInfo(id);
        if (info == null || info.creative) return false;
        if (!info.special || isOwnedBy(prototype, machine)) return true;
        boolean matched = false;
        for (String key : spotKinds) {
            HatchElement kind = kindsByKey.get(key);
            if (kind == null || !kind.matchesHatch(prototype)) continue;
            if (namesSpecial(kind, prototype)) return true;
            matched = true;
        }
        return !matched && !spotKinds.isEmpty();
    }

    public static boolean isCreative(int id) {
        HatchInfo info = hatchInfo(id);
        return info != null && info.creative;
    }

    private static boolean isSpecial(Class<?> type) {
        for (Owner owner : OWNERS) {
            if (owner.hatch()
                .isAssignableFrom(type)) return true;
        }
        for (HatchElement kind : KINDS) {
            for (Class<?> blacklisted : kind.mteBlacklist()) {
                if (blacklisted.isAssignableFrom(type)) return true;
            }
        }
        return false;
    }

    private static boolean isBlacklisted(HatchElement kind, IMetaTileEntity prototype) {
        for (Class<?> type : kind.mteBlacklist()) {
            if (type.isInstance(prototype)) return true;
        }
        return false;
    }

    private static boolean isOwnedBy(IMetaTileEntity prototype, IMetaTileEntity machine) {
        for (Owner owner : OWNERS) {
            if (!owner.hatch()
                .isInstance(prototype)) continue;
            for (Class<?> type : owner.machines()) {
                if (type.isInstance(machine)) return true;
            }
        }
        return false;
    }

    private static boolean namesSpecial(HatchElement kind, IMetaTileEntity prototype) {
        for (Class<?> type : kind.mteClasses()) {
            if (type.isInstance(prototype) && isSpecial(type)) return true;
        }
        return false;
    }

    private static boolean isAny(IMetaTileEntity prototype, Class<?>[] types) {
        for (Class<?> type : types) {
            if (type.isInstance(prototype)) return true;
        }
        return false;
    }

    public static IMetaTileEntity prototype(int id) {
        return id > 0 && id < GregTechAPI.METATILEENTITIES.length ? GregTechAPI.METATILEENTITIES[id] : null;
    }

    // For files: the ids of StructureLib's machines come from block ids, which differ between worlds.
    public static String keyOf(int id) {
        return id < ProjectorContainers.FIRST_ID ? Integer.toString(id) : ProjectorContainers.className(id);
    }

    public static int byKey(String key) {
        Integer id = Ints.tryParse(key);
        if (id == null) return ProjectorContainers.idOf(key);
        return id < ProjectorContainers.FIRST_ID ? id : 0;
    }

    public static boolean isSupported(int id) {
        if (id >= ProjectorContainers.FIRST_ID) return !ProjectorContainers.className(id)
            .isEmpty();
        return prototype(id) instanceof IConstructable;
    }

    public static boolean isRetired(int id) {
        return prototype(id) instanceof RecipeMapWorkable machine && machine.isDeprecated();
    }

    public static boolean isOwn(int id) {
        IMetaTileEntity prototype = prototype(id);
        return prototype != null && prototype.getClass()
            .getName()
            .startsWith(OWN_PACKAGE);
    }

    public static synchronized int[] supported() {
        if (supported == null) {
            IntArrayList ids = new IntArrayList();
            for (int id = 1; id < GregTechAPI.METATILEENTITIES.length; id++) {
                if (isSupported(id)) ids.add(id);
            }
            ProjectorContainers.appendTo(ids);
            supported = ids.toIntArray();
        }
        return supported;
    }

    public static int[] hatches() {
        if (catalog == null) indexHatches();
        return hatches;
    }

    private static HatchInfo hatchInfo(int id) {
        HatchInfo[] all = catalog;
        if (all == null) all = indexHatches();
        return id > 0 && id < all.length ? all[id] : null;
    }

    // Publish only after every series has been resolved. Both the client and the simulation read this index.
    private static synchronized HatchInfo[] indexHatches() {
        if (catalog != null) return catalog;
        HatchInfo[] all = new HatchInfo[GregTechAPI.METATILEENTITIES.length];
        IntArrayList ids = new IntArrayList();
        Map<String, IntArrayList> groups = new HashMap<>();
        Map<Class<?>, Boolean> special = new HashMap<>();
        Map<String, HatchElement> names = new HashMap<>();
        for (HatchElement kind : KINDS) {
            for (String key : kind.getDescriptionLangKeys()) names.put(key, kind);
        }
        for (int id = 1; id < all.length; id++) {
            if (!(prototype(id) instanceof MTEHatch hatch)) continue;
            ids.add(id);
            boolean creative = isAny(hatch, CREATIVE);
            String prefix = creative ? null : tierPrefix(hatch);
            String key = prefix == null ? null : seriesKey(hatch) + "|" + prefix;
            if (key != null) groups.computeIfAbsent(key, k -> new IntArrayList())
                .add(id);
            int depth = 0;
            for (Class<?> type = hatch.getClass(); type != null; type = type.getSuperclass()) depth++;
            all[id] = new HatchInfo(
                resolveKind(hatch),
                depth,
                hatch.mTier,
                key,
                creative,
                special.computeIfAbsent(hatch.getClass(), ProjectorMachines::isSpecial));
        }
        for (IntArrayList group : groups.values()) {
            if (group.size() > 1 && uniqueTiers(group)) continue;
            for (int id : group) {
                HatchInfo h = all[id];
                all[id] = new HatchInfo(h.kind, h.depth, h.tier, null, h.creative, h.special);
            }
        }
        kindsByKey = names;
        hatches = ids.toIntArray();
        catalog = all;
        return all;
    }

    public static String seriesOf(int id) {
        HatchInfo info = hatchInfo(id);
        return info == null ? null : info.series;
    }

    private static boolean uniqueTiers(IntArrayList ids) {
        IntOpenHashSet tiers = new IntOpenHashSet();
        for (int id : ids) if (!tiers.add(tier(id))) return false;
        return true;
    }

    private static String tierPrefix(MTEHatch hatch) {
        String name = hatch.getMetaName();
        int tier = hatch.mTier;
        if (tier < 0 || tier >= GTValues.VN.length) return null;
        String voltage = GTValues.VN[tier];
        int start = name.length() - voltage.length();
        if (start > 0 && name.regionMatches(true, start, voltage, 0, voltage.length())) return name.substring(0, start);
        int end = name.length();
        while (end > 0 && Character.isDigit(name.charAt(end - 1))) end--;
        if (end == 0 || end == name.length()) return null;
        // Module numbers may start at T1 for ZPM. Only siblings with the same offset form a series.
        int number = 0;
        for (int i = end; i < name.length(); i++) {
            number = number * 10 + Character.digit(name.charAt(i), 10);
            if (number > GTValues.VN.length) return null;
        }
        int offset = tier - number;
        return name.substring(0, end) + "#" + offset;
    }

    private static String seriesKey(IMetaTileEntity prototype) {
        String key = prototype.getClass()
            .getName();
        if (!(prototype instanceof IDualInputHatch dual)) return key;
        return key + (dual.supportsFluids() ? "|fluid" : "|item");
    }

    public static HatchElement kindOf(int id) {
        HatchInfo info = hatchInfo(id);
        return info == null ? null : info.kind;
    }

    // Prefer a dedicated role over a broad one that accepts several unrelated implementations.
    private static HatchElement resolveKind(MTEHatch hatch) {
        HatchElement best = null;
        int width = Integer.MAX_VALUE;
        Class<?> closest = null;
        for (HatchElement kind : KINDS) {
            if (!kind.matchesHatch(hatch) || isBlacklisted(kind, hatch)) continue;
            List<? extends Class<?>> types = kind.mteClasses();
            for (Class<?> type : types) {
                if (!type.isInstance(hatch)) continue;
                if (types.size() < width
                    || types.size() == width && closest != type && closest.isAssignableFrom(type)) {
                    width = types.size();
                    best = kind;
                    closest = type;
                }
            }
        }
        return best;
    }

    public static synchronized int[] probeHatches(int preferredTier) {
        int[] cached = PROBES.get(preferredTier);
        if (cached != null) return cached;
        Map<Object, IntArrayList> roles = new LinkedHashMap<>();
        for (int id : hatches()) {
            HatchInfo info = catalog[id];
            if (info.special) continue;
            Object role = info.kind;
            if (role == null) {
                Class<?> type = prototype(id).getClass();
                while (type.getSuperclass() != MTEHatch.class) type = type.getSuperclass();
                role = type;
            }
            roles.computeIfAbsent(role, key -> new IntArrayList())
                .add(id);
        }
        IntArrayList probes = new IntArrayList();
        roles.forEach((role, ids) -> {
            if (role instanceof Class<?> && ids.size() == 1) return;
            int best = 0;
            for (int id : ids) {
                if (catalog[id].creative) continue;
                if (best == 0 || compareHatches(id, best, preferredTier) < 0) best = id;
            }
            if (best != 0) probes.add(best);
        });
        int[] ids = probes.toIntArray();
        PROBES.put(preferredTier, ids);
        return ids;
    }

    // Kind before tier, so a spot shared by several kinds gets the same kind at every tier.
    public static int compareHatches(int first, int second, int preferredTier) {
        HatchInfo a = hatchInfo(first), b = hatchInfo(second);
        int depth = Integer.compare(a.depth, b.depth);
        if (depth != 0) return depth;
        int kind = Integer.compare(
            a.kind == null ? KINDS.length : a.kind.ordinal(),
            b.kind == null ? KINDS.length : b.kind.ordinal());
        if (kind != 0) return kind;
        int tier = Integer.compare(Math.abs(a.tier - preferredTier), Math.abs(b.tier - preferredTier));
        return tier != 0 ? tier : Integer.compare(first, second);
    }

    public static boolean isHatch(int id) {
        return prototype(id) instanceof MTEHatch;
    }

    public static int tier(int id) {
        HatchInfo[] all = catalog;
        if (all != null && id > 0 && id < all.length && all[id] != null) return all[id].tier;
        return prototype(id) instanceof MTETieredMachineBlock tiered ? tiered.mTier : -1;
    }

    public static ItemStack stackOf(int id) {
        if (id >= ProjectorContainers.FIRST_ID) return ProjectorContainers.stackOf(id);
        return prototype(id) == null ? null : new ItemStack(GregTechAPI.sBlockMachines, 1, id);
    }

    public static int idOf(ItemStack stack) {
        if (stack == null || stack.getItem() != Item.getItemFromBlock(GregTechAPI.sBlockMachines)) return 0;
        return prototype(stack.getItemDamage()) == null ? 0 : stack.getItemDamage();
    }

    public static int supportedIdOf(ItemStack stack) {
        int id = idOf(stack);
        if (id == 0) return stack == null ? 0 : ProjectorContainers.idOf(stack);
        return isSupported(id) ? id : 0;
    }

    public static int controllerId(TileEntity tile) {
        if (tile == null) return 0;
        if (tile instanceof IGregTechTileEntity base)
            return isSupported(base.getMetaTileID()) ? base.getMetaTileID() : 0;
        return ProjectorContainers.idOf(
            tile.getClass()
                .getCanonicalName());
    }

    public static ExtendedFacing controllerFacing(TileEntity tile) {
        if (tile instanceof IGregTechTileEntity base) {
            if (base.getMetaTileEntity() instanceof IAlignment alignment) return alignment.getExtendedFacing();
            Predicate<ExtendedFacing> valid = validFacings(base.getMetaTileID());
            return ProjectorOrientation.withFront(ProjectorOrientation.canonical(valid), base.getFrontFacing(), valid);
        }
        return ProjectorContainers.facing(tile);
    }

    public static Predicate<ExtendedFacing> validFacings(int id) {
        if (id >= ProjectorContainers.FIRST_ID)
            return facing -> facing.getDirection().offsetY == 0 && facing.getRotation() == Rotation.NORMAL
                && facing.getFlip() == Flip.NONE;
        IMetaTileEntity prototype = prototype(id);
        if (prototype instanceof IAlignment alignment) return alignment::isNewExtendedFacingValid;
        return facing -> facing.getRotation() == Rotation.NORMAL && facing.getFlip() == Flip.NONE
            && prototype != null
            && prototype.isFacingValid(facing.getDirection());
    }
}
