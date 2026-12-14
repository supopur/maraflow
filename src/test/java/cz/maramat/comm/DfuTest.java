package cz.maramat.comm;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DfuTest {

    private static final String DFU_UTIL = "/opt/homebrew/bin/dfu-util";
    private static final String STM_CLI = "C:\\STM32CubeProgrammer\\bin\\STM32_Programmer_CLI.exe";

    @Test
    void dfuUtilListingFindsTheRomBootloader() {
        String found = """
                dfu-util 0.11
                Found DFU: [0483:df11] ver=2200, devnum=7, cfg=1, intf=0, path="1-1", alt=0, name="@Internal Flash  /0x08000000/04*016Kg,01*064Kg,07*128Kg", serial="3866386A3233"
                """;
        assertTrue(Dfu.deviceListed(DFU_UTIL, found));
        assertFalse(Dfu.deviceListed(DFU_UTIL, "dfu-util 0.11\n"));
        assertFalse(Dfu.deviceListed(DFU_UTIL, "Found DFU: [1209:abcd] ver=0100"));
        assertFalse(Dfu.deviceListed(DFU_UTIL, null));
    }

    @Test
    void stm32CliListing() {
        assertTrue(Dfu.deviceListed(STM_CLI, "===== DFU Interface   =====\nTotal number of available STM32 device in DFU mode: 1\n  Device Index           : USB1\n"));
        assertFalse(Dfu.deviceListed(STM_CLI, "===== DFU Interface   =====\nNo STM32 device in DFU mode connected\n"));
    }

    @Test
    void flashCommands() {
        Path bin = Path.of("/tmp/F407PLC.bin");
        assertEquals(List.of(DFU_UTIL, "-d", "0483:df11", "-a", "0", "-s", "0x08000000:leave", "-D", bin.toAbsolutePath().toString()),
                Dfu.flashCommand(DFU_UTIL, bin));
        assertEquals(List.of(STM_CLI, "-c", "port=USB1", "-w", bin.toAbsolutePath().toString(), "0x08000000", "-v", "-s"),
                Dfu.flashCommand(STM_CLI, bin));
        assertEquals(List.of(DFU_UTIL, "-l"), Dfu.listCommand(DFU_UTIL));
        assertEquals(List.of(STM_CLI, "-l", "usb"), Dfu.listCommand(STM_CLI));
    }

    @Test
    void dfuUtilProgressCountsOnlyTheDownload() {
        assertEquals(-1, Dfu.progressPercent(DFU_UTIL, "Erase   \t[=========                ]  36%        53248 bytes"));
        assertEquals(42, Dfu.progressPercent(DFU_UTIL, "Download\t[==========               ]  42%        61440 bytes"));
        assertEquals(100, Dfu.progressPercent(DFU_UTIL, "Download\t[=========================] 100%       146612 bytes"));
        assertEquals(-1, Dfu.progressPercent(DFU_UTIL, "Download done."));
        assertEquals(-1, Dfu.progressPercent(DFU_UTIL, null));
    }

    @Test
    void stm32CliProgress() {
        assertEquals(57, Dfu.progressPercent(STM_CLI, "  ███████████████              57%"));
        assertEquals(-1, Dfu.progressPercent(STM_CLI, "Memory Programming ..."));
    }

    @Test
    void firmwareTag(@TempDir Path dir) throws Exception {
        Path fw = dir.resolve("F407PLC.bin");
        byte[] head = {0x00, 0x00, 0x02, 0x20, (byte) 0xC1, 0x01, 0x00, 0x08};
        byte[] tag = "xxMARAFW:1.1.1:0407;yy".getBytes(StandardCharsets.US_ASCII);
        byte[] all = new byte[head.length + tag.length + 4];
        System.arraycopy(head, 0, all, 0, head.length);
        System.arraycopy(tag, 0, all, head.length, tag.length);
        all[all.length - 1] = (byte) 0xFF;
        Files.write(fw, all);
        Dfu.FirmwareTag t = Dfu.readTag(fw);
        assertEquals("1.1.1", t.version());
        assertEquals(0x0407, t.model());

        Path other = dir.resolve("other.bin");
        Files.write(other, new byte[]{1, 2, 3, (byte) 0xFF});
        assertNull(Dfu.readTag(other));
    }

    private static byte[] vectorTable(long sp, long reset, int len) {
        byte[] b = new byte[len];
        for (int i = 0; i < 4; i++) {
            b[i] = (byte) (sp >> (8 * i));
            b[4 + i] = (byte) (reset >> (8 * i));
        }
        return b;
    }

    @Test
    void onlyRawBinImagesCanBeFlashed(@TempDir Path dir) throws Exception {
        Path good = dir.resolve("F407PLC.bin");
        Files.write(good, vectorTable(0x20020000L, 0x080001C1L, 4096));
        assertNull(Dfu.rawImageProblem(good));

        Path ccm = dir.resolve("ccm.bin");
        Files.write(ccm, vectorTable(0x10010000L, 0x08000201L, 64));
        assertNull(Dfu.rawImageProblem(ccm));

        Path elfNamedBin = dir.resolve("firmware.bin");
        byte[] elf = new byte[64];
        elf[0] = 0x7F; elf[1] = 'E'; elf[2] = 'L'; elf[3] = 'F';
        Files.write(elfNamedBin, elf);
        assertTrue(Dfu.rawImageProblem(elfNamedBin).contains("ELF"));

        Path elf2 = dir.resolve("F407PLC.elf");
        Files.write(elf2, vectorTable(0x20020000L, 0x080001C1L, 64));
        assertTrue(Dfu.rawImageProblem(elf2).contains(".elf"));

        Path hex = dir.resolve("fw.bin");
        Files.write(hex, ":020000040800F2\n:10000000".getBytes(StandardCharsets.US_ASCII));
        assertTrue(Dfu.rawImageProblem(hex).contains("HEX"));

        Path evenReset = dir.resolve("even.bin");
        Files.write(evenReset, vectorTable(0x20020000L, 0x080001C0L, 64));
        assertTrue(Dfu.rawImageProblem(evenReset).contains("vector table"));

        Path zeros = dir.resolve("zeros.bin");
        Files.write(zeros, new byte[64]);
        assertTrue(Dfu.rawImageProblem(zeros).contains("vector table"));

        Path tiny = dir.resolve("tiny.bin");
        Files.write(tiny, new byte[]{1, 2});
        assertTrue(Dfu.rawImageProblem(tiny).contains("too small"));
    }
}
