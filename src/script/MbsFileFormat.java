import java.io.BufferedOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import com.science.gtnl.utils.structure.MbsCodec;

public class MbsFileFormat {

    public static List<List<String>> parseCsvText(String text) {
        List<List<String>> structure = new ArrayList<>();
        for (String line : text.split("\\R", -1)) {
            if (!line.isEmpty()) {
                List<String> row = new ArrayList<>();
                for (String cell : line.split(",", -1)) {
                    row.add(cell);
                }
                structure.add(row);
            }
        }
        return structure;
    }

    public static void write(Path path, List<List<String>> structure) throws IOException {
        String[][] shape = new String[structure.size()][];
        int index = 0;
        for (List<String> layer : structure) {
            shape[index++] = layer.toArray(new String[0]);
        }
        MbsCodec.write(new BufferedOutputStream(Files.newOutputStream(path)), shape);
    }

    public static List<List<String>> read(Path path) throws IOException {
        String[][] shape = MbsCodec.read(Files.newInputStream(path));
        List<List<String>> structure = new ArrayList<>(shape.length);
        for (String[] layer : shape) {
            structure.add(new ArrayList<>(Arrays.asList(layer)));
        }
        return structure;
    }

    public static String toCsvText(List<List<String>> structure) {
        StringBuilder text = new StringBuilder();
        for (List<String> row : structure) {
            text.append(String.join(",", row)).append('\n');
        }
        return text.toString();
    }
}
