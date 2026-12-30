package com.science.gtnl.utils;

import java.io.IOException;
import java.io.InputStream;
import java.util.IdentityHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import net.minecraft.block.Block;

import com.google.common.base.CharMatcher;
import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.utils.structure.MbsCodec;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.common.blocks.BlockCasingsAbstract;

public class StructureUtils {

    private static final Pattern UPPERCASE_LETTERS = Pattern.compile("[A-Z]");

    public static String BASE_PATH = "/assets/";
    public static ConcurrentHashMap<String, String[][]> MULTIBLOCK_CACHE = new ConcurrentHashMap<>();

    public static String[][] readStructureFromFile(String fileName) {
        return MULTIBLOCK_CACHE.computeIfAbsent(fileName, StructureUtils::loadStructure);
    }

    /** For callers that retain a compiled definition and can discard the source matrix. */
    public static String[][] loadStructure(String fileName) {
        String filePath = BASE_PATH + fileName.replace(':', '/') + ".mbs";
        InputStream input = StructureUtils.class.getResourceAsStream(filePath);
        if (input == null) throw new IllegalArgumentException("Unable to read structure file: " + fileName);
        try {
            return MbsCodec.read(input);
        } catch (IOException e) {
            ScienceNotLeisure.LOG.error("Failed to load structure file: {}", fileName, e);
            throw new IllegalStateException("Failed to load multiblock structure: " + fileName, e);
        }
    }

    public static String[][] transposeStructure(String[][] original) {
        if (original == null || original.length == 0) {
            throw new IllegalArgumentException("Matrix is empty and cannot be transposed.");
        }

        int rows = original.length;
        int cols = original[0].length;
        String[][] transposed = new String[cols][rows];

        for (int i = 0; i < rows; i++) {
            for (int j = 0; j < cols; j++) {
                transposed[j][i] = original[i][j];
            }
        }

        return transposed;
    }

    public static void printStructure(String[][] structure) {
        for (String[] row : structure) {
            ScienceNotLeisure.LOG.debug("{}", String.join(",", row));
        }
    }

    public static void setStringBlockXZ(IGregTechTileEntity aBaseMetaTileEntity, int offSetX, int offSetY, int offSetZ,
        String[][] structureString, boolean isStructureFlipped, String targetString, Block targetBlock,
        int targetMeta) {
        // Tooltip prototypes have no world.
        if (aBaseMetaTileEntity.getWorld() == null) return;
        int mDirectionX = aBaseMetaTileEntity.getFrontFacing().offsetX;
        int mDirectionZ = aBaseMetaTileEntity.getFrontFacing().offsetZ;
        int xDir = 0;
        int zDir = 0;
        if (mDirectionX == 1) {
            xDir = 1;
            zDir = 1;
        } else if (mDirectionX == -1) {
            xDir = -1;
            zDir = -1;
        }
        if (mDirectionZ == 1) {
            xDir = -1;
            zDir = 1;
        } else if (mDirectionZ == -1) {
            xDir = 1;
            zDir = -1;
        }
        if (targetString == null || targetString.length() != 1) return;
        char symbol = targetString.charAt(0);
        int lengthX = structureString[0][0].length();
        int lengthY = structureString.length;
        int lengthZ = structureString[0].length;
        for (int x = 0; x < lengthX; x++) {
            for (int z = 0; z < lengthZ; z++) {
                for (int y = 0; y < lengthY; y++) {
                    if (structureString[y][z].charAt(x) != symbol) continue;

                    int aX = (offSetX - x) * xDir;
                    int aY = offSetY - y;
                    int aZ = (offSetZ - z) * zDir;
                    if (mDirectionX == 1 || mDirectionX == -1) {
                        int temp = aX;
                        aX = aZ;
                        aZ = temp;
                    }
                    if (isStructureFlipped) {
                        if (mDirectionX == 1 || mDirectionX == -1) {
                            aZ = -aZ;
                        } else {
                            aX = -aX;
                        }
                    }

                    aBaseMetaTileEntity.getWorld()
                        .setBlock(
                            aBaseMetaTileEntity.getXCoord() + aX,
                            aBaseMetaTileEntity.getYCoord() + aY,
                            aBaseMetaTileEntity.getZCoord() + aZ,
                            targetBlock,
                            targetMeta,
                            3);
                }
            }
        }
    }

    public static void setStringBlockXZ(IGregTechTileEntity aBaseMetaTileEntity, int offSetX, int offSetY, int offSetZ,
        String[][] structureString, boolean isStructureFlipped, String targetString, Block targetBlock) {
        setStringBlockXZ(
            aBaseMetaTileEntity,
            offSetX,
            offSetY,
            offSetZ,
            structureString,
            isStructureFlipped,
            targetString,
            targetBlock,
            0);
    }

    public static String[][] replaceLetters(String[][] array, String replacement) {
        String[][] outputArray = new String[array.length][];
        // MBS layers share immutable rows through the decoder's string dictionary.
        var converted = new IdentityHashMap<String, String>();
        UnaryOperator<String> convert = letterReplacement(replacement);
        for (int i = 0; i < array.length; i++) {
            outputArray[i] = new String[array[i].length];
            for (int j = 0; j < array[i].length; j++) {
                outputArray[i][j] = converted.computeIfAbsent(array[i][j], convert);
            }
        }
        return outputArray;
    }

    private static UnaryOperator<String> letterReplacement(String replacement) {
        if (replacement.length() == 1 && Character.isLetter(replacement.charAt(0))) {
            char letter = replacement.charAt(0);
            CharMatcher uppercase = CharMatcher.inRange('A', 'Z');
            return row -> uppercase.replaceFrom(row, letter);
        }
        Matcher matcher = UPPERCASE_LETTERS.matcher("");
        return row -> matcher.reset(row)
            .replaceAll(replacement);
    }

    public static int getTextureIndex(Block block, int meta) {
        return ((BlockCasingsAbstract) block).getTextureIndex(meta);
    }
}
