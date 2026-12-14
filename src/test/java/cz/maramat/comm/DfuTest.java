package cz.maramat.comm;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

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

    @Test
    void candidateToolsWindowsOrderingDedupeAndMissingSkipped() {
        Path bundledDir = Path.of("C:\\Program Files\\MaraFlow\\app\\dfu-util");
        String bundledDfu = "C:\\Program Files\\MaraFlow\\app\\dfu-util\\dfu-util.exe";
        String pathStm = "C:\\ST\\STM32_Programmer_CLI.exe";
        String pathDfu = "C:\\tools\\dfu-util.exe";
        String pfStm = "C:\\Program Files\\STMicroelectronics\\STM32Cube\\STM32CubeProgrammer\\bin\\STM32_Programmer_CLI.exe";
        String pf86Stm = "C:\\Program Files (x86)\\STMicroelectronics\\STM32Cube\\STM32CubeProgrammer\\bin\\STM32_Programmer_CLI.exe";
        String localStm = "C:\\Users\\alice\\AppData\\Local\\Programs\\STMicroelectronics\\STM32Cube\\STM32CubeProgrammer\\bin\\STM32_Programmer_CLI.exe";

        // pathStm comes first in PATH, and pfStm is duplicated in PATH with different case
        String pathEnv = "\"C:\\ST\";C:\\tools;c:\\program files\\STMicroelectronics\\STM32Cube\\STM32CubeProgrammer\\bin";
        Map<String, String> env = Map.of(
                "ProgramFiles", "C:\\Program Files",
                "ProgramFiles(x86)", "C:\\Program Files (x86)",
                "LOCALAPPDATA", "C:\\Users\\alice\\AppData\\Local");

        Set<String> presentLower = Set.of(bundledDfu, pathDfu, pathStm, pfStm, localStm).stream()
                .map(s -> s.toLowerCase(java.util.Locale.ROOT))
                .collect(Collectors.toSet());

        List<String> tools = Dfu.candidateTools(
                "Windows 11", pathEnv, "C:\\Users\\alice", env, bundledDir,
                p -> presentLower.contains(p.toString().toLowerCase(java.util.Locale.ROOT)));

        assertEquals(List.of(
                bundledDfu,
                pathDfu,
                pathStm,
                "c:\\program files\\STMicroelectronics\\STM32Cube\\STM32CubeProgrammer\\bin\\STM32_Programmer_CLI.exe",
                localStm), tools);
        assertFalse(tools.contains(pf86Stm));
    }

    @Test
    void candidateToolsMacOsOrderingAndDedupe(@TempDir Path dir) {
        Path bundledDir = dir.resolve("dfu-util");
        Path bundled = bundledDir.resolve("dfu-util");
        Path homebrew = Path.of("/opt/homebrew/bin/dfu-util");
        Path usrLocal = Path.of("/usr/local/bin/dfu-util");
        Path macOsCli = Path.of("/Applications/STMicroelectronics/STM32Cube/STM32CubeProgrammer/STM32CubeProgrammer.app/Contents/MacOs/bin/STM32_Programmer_CLI");
        Path resourcesCli = Path.of("/Applications/STMicroelectronics/STM32Cube/STM32CubeProgrammer/STM32CubeProgrammer.app/Contents/Resources/bin/STM32_Programmer_CLI");

        Set<Path> present = Set.of(bundled, homebrew, resourcesCli);
        // /opt/homebrew/bin is on PATH and also a known path -> deduplicated
        List<String> tools = Dfu.candidateTools(
                "Mac OS X", "/opt/homebrew/bin:/usr/bin", "/Users/alice", Map.of(), bundledDir, present::contains);

        assertEquals(List.of(bundled.toString(), homebrew.toString(), resourcesCli.toString()), tools);
        assertFalse(tools.contains(usrLocal.toString()));
        assertFalse(tools.contains(macOsCli.toString()));
    }

    @Test
    void candidateToolsLinuxUserHomeAndKnownPaths(@TempDir Path dir) {
        Path bundledDir = dir.resolve("dfu-util");
        Path bundled = bundledDir.resolve("dfu-util");
        Path usrBin = Path.of("/usr/bin/dfu-util");
        Path homeCli = Path.of("/home/alice/STMicroelectronics/STM32Cube/STM32CubeProgrammer/bin/STM32_Programmer_CLI");
        Path optCli = Path.of("/opt/st/stm32cubeprogrammer/bin/STM32_Programmer_CLI");

        Set<Path> present = Set.of(bundled, usrBin, homeCli, optCli);
        List<String> tools = Dfu.candidateTools(
                "Linux", "/usr/local/bin", "/home/alice", Map.of(), bundledDir, present::contains);

        assertEquals(List.of(bundled.toString(), usrBin.toString(), homeCli.toString(), optCli.toString()), tools);

        // Without bundledDir (dev run), bundled tool is omitted
        List<String> devTools = Dfu.candidateTools(
                "Linux", "", "/home/alice", Map.of(), null, present::contains);
        assertEquals(List.of(usrBin.toString(), homeCli.toString(), optCli.toString()), devTools);
    }

    @Test
    void listingStatusDistinguishesAttachedPermissionDeniedAndAbsent() {
        String attached = "dfu-util 0.11\nFound DFU: [0483:df11] ver=2200, devnum=7, cfg=1, intf=0, alt=0\n";
        assertEquals(Dfu.Status.ATTACHED, Dfu.listingStatus(DFU_UTIL, attached));

        assertEquals(Dfu.Status.ABSENT, Dfu.listingStatus(DFU_UTIL, "dfu-util 0.11\n"));
        assertEquals(Dfu.Status.ABSENT, Dfu.listingStatus(DFU_UTIL, "Found DFU: [1209:abcd] ver=0100\n"));
        assertEquals(Dfu.Status.ABSENT, Dfu.listingStatus(DFU_UTIL, null));

        String noPerm = "dfu-util 0.11\ndfu-util: Cannot open DFU device 0483:df11 found on devnum 4 (LIBUSB_ERROR_ACCESS)\n";
        assertEquals(Dfu.Status.NO_PERMISSION, Dfu.listingStatus(DFU_UTIL, noPerm));
        assertEquals(Dfu.Status.NO_PERMISSION,
                Dfu.listingStatus(DFU_UTIL, "Cannot open DFU device 0483:df11"));
        assertEquals(Dfu.Status.NO_PERMISSION,
                Dfu.listingStatus(DFU_UTIL, "LIBUSB_ERROR_ACCESS opening 0483:DF11"));
        assertEquals(Dfu.Status.ABSENT,
                Dfu.listingStatus(DFU_UTIL, "Cannot open DFU device 1209:abcd (LIBUSB_ERROR_ACCESS)"));

        assertEquals(Dfu.Status.ATTACHED, Dfu.listingStatus(STM_CLI,
                "===== DFU Interface   =====\nTotal number of available STM32 device in DFU mode: 1\n  Device Index           : USB1\n"));
        assertEquals(Dfu.Status.ABSENT, Dfu.listingStatus(STM_CLI,
                "===== DFU Interface   =====\nNo STM32 device in DFU mode connected\n"));
        assertEquals(Dfu.Status.ABSENT, Dfu.listingStatus(STM_CLI, null));
    }

    @Test
    void hintsContainExpectedGuidanceWithoutEmDashes() {
        String install = Dfu.installHint();
        assertTrue(install.contains("Reinstalling MaraFlow"));
        assertTrue(install.contains("dfu-util"));
        assertTrue(install.contains("STM32CubeProgrammer"));
        assertFalse(install.contains("\u2014"));

        String udev = Dfu.linuxUdevHint();
        assertTrue(udev.contains("/etc/udev/rules.d/50-stm32-dfu.rules"));
        assertTrue(udev.contains("SUBSYSTEM==\"usb\", ATTR{idVendor}==\"0483\", ATTR{idProduct}==\"df11\", MODE=\"0666\", TAG+=\"uaccess\""));
        assertTrue(udev.contains("sudo udevadm control --reload-rules"));
        assertFalse(udev.contains("\u2014"));

        assertEquals(Dfu.Probe.ABSENT, Dfu.probe(List.of()));
    }
}
