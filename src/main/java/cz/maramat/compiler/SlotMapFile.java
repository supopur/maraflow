package cz.maramat.compiler;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.util.Map;
import java.util.Properties;

/**
 * Writes {@code <project>.mfl.slots}: the operand to VM slot table of an uploaded program,
 * tagged with the program CRC so consumers (Maraview's Web HMI) can detect a stale map.
 */
public final class SlotMapFile {

    private static final String[] TYPES = {"BOOL", "INT", "LONG", "FLOAT"};
    private static final int HEADER_CRC_OFFSET = 12;

    private SlotMapFile() {
    }

    public static void write(File projectFile, MflwEmitter.EmittedProgram program) throws IOException {
        if (projectFile == null || program == null) return;
        Properties props = new Properties();
        int crc = ByteBuffer.wrap(program.image()).order(ByteOrder.LITTLE_ENDIAN).getInt(HEADER_CRC_OFFSET);
        props.setProperty("crc32", Integer.toHexString(crc));
        for (Map.Entry<String, Integer> e : program.operandToSlot().entrySet()) {
            int slot = e.getValue();
            props.setProperty("slot." + e.getKey(), TYPES[(slot >>> 14) & 3] + ":" + (slot & 0x3FFF));
        }
        try (OutputStream out = Files.newOutputStream(new File(projectFile.getPath() + ".slots").toPath())) {
            props.store(out, "MaraVM slot map");
        }
    }
}
