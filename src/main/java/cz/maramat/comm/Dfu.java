package cz.maramat.comm;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * USB DFU helpers for the firmware flasher: finds dfu-util or STM32_Programmer_CLI, asks it whether an STM32
 * in ROM DFU mode (0483:df11) is attached, builds the flash command and reads its progress. Also reads the
 * {@code MARAFW:x.y.z:mmmm;} tag that firmware images carry, so a picked file can be named and checked.
 */
public final class Dfu {

    public static final String DFU_VID_PID = "0483:df11";
    public static final long FLASH_BASE = 0x08000000L;

    private static final Pattern PERCENT = Pattern.compile("(\\d{1,3})\\s*%");
    private static final Pattern FW_TAG = Pattern.compile("MARAFW:(\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}):([0-9A-Fa-f]{4});");

    /** The version and model a firmware image declares. */
    public record FirmwareTag(String version, int model) {}

    private Dfu() {}

    public static boolean isStm32Cli(String tool) {
        return tool.toLowerCase(Locale.ROOT).contains("stm32_programmer_cli");
    }

    /** dfu-util or STM32_Programmer_CLI from PATH or the usual install folders, or null. */
    public static String detectTool() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        boolean win = os.contains("win");
        String dfuName = win ? "dfu-util.exe" : "dfu-util";
        String stmName = win ? "STM32_Programmer_CLI.exe" : "STM32_Programmer_CLI";

        String pathEnv = System.getenv("PATH");
        if (pathEnv != null) {
            for (String dir : pathEnv.split(File.pathSeparator)) {
                if (dir.isBlank()) continue;
                Path d = Path.of(dir.trim(), dfuName);
                if (Files.isExecutable(d)) return d.toString();
                Path s = Path.of(dir.trim(), stmName);
                if (Files.isExecutable(s)) return s.toString();
            }
        }
        List<String> candidates = win
                ? List.of(
                        "C:\\Program Files\\STMicroelectronics\\STM32Cube\\STM32CubeProgrammer\\bin\\STM32_Programmer_CLI.exe",
                        "C:\\Program Files (x86)\\STMicroelectronics\\STM32Cube\\STM32CubeProgrammer\\bin\\STM32_Programmer_CLI.exe")
                : List.of(
                        "/opt/homebrew/bin/dfu-util",
                        "/usr/local/bin/dfu-util",
                        "/usr/bin/dfu-util",
                        "/Applications/STMicroelectronics/STM32Cube/STM32CubeProgrammer/STM32CubeProgrammer.app/Contents/MacOs/bin/STM32_Programmer_CLI");
        for (String c : candidates) {
            if (Files.isExecutable(Path.of(c))) return c;
        }
        return null;
    }

    public static String installHint() {
        return "Install dfu-util (macOS: brew install dfu-util, Linux: sudo apt install dfu-util)\n"
                + "or STM32CubeProgrammer (Windows).";
    }

    public static List<String> listCommand(String tool) {
        return isStm32Cli(tool) ? List.of(tool, "-l", "usb") : List.of(tool, "-l");
    }

    /** True when the tool's device listing shows an STM32 in ROM DFU mode. */
    public static boolean deviceListed(String tool, String listOutput) {
        if (listOutput == null) return false;
        if (isStm32Cli(tool)) return listOutput.contains("Device Index");
        return listOutput.toLowerCase(Locale.ROOT).contains("[" + DFU_VID_PID + "]");
    }

    /** Runs the tool's listing (a few seconds at most) and reports whether the DFU device is attached. */
    public static boolean deviceAttached(String tool) {
        try {
            Process p = new ProcessBuilder(listCommand(tool)).redirectErrorStream(true).start();
            byte[][] holder = new byte[1][];
            Thread reader = Thread.ofVirtual().start(() -> {
                try (InputStream in = p.getInputStream()) {
                    holder[0] = in.readAllBytes();
                } catch (IOException ignored) {}
            });
            if (!p.waitFor(10, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                reader.join(500);
                return false;
            }
            reader.join(500);
            byte[] out = holder[0] != null ? holder[0] : new byte[0];
            return deviceListed(tool, new String(out, StandardCharsets.UTF_8));
        } catch (IOException e) {
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /** Writes a .bin to the start of flash and starts it. */
    public static List<String> flashCommand(String tool, Path bin) {
        String file = bin.toAbsolutePath().toString();
        String base = String.format(Locale.ROOT, "0x%08X", FLASH_BASE);
        if (isStm32Cli(tool)) {
            return List.of(tool, "-c", "port=USB1", "-w", file, base, "-v", "-s");
        }
        return List.of(tool, "-d", DFU_VID_PID, "-a", "0", "-s", base + ":leave", "-D", file);
    }

    /**
     * Progress in percent from one line (or carriage-return segment) of the tool's output, or -1. dfu-util
     * prints separate erase and download bars; only the download counts.
     */
    public static int progressPercent(String tool, String line) {
        if (line == null) return -1;
        if (!isStm32Cli(tool) && !line.toLowerCase(Locale.ROOT).contains("download")) return -1;
        Matcher m = PERCENT.matcher(line);
        int last = -1;
        while (m.find()) last = Integer.parseInt(m.group(1));
        return last >= 0 && last <= 100 ? last : -1;
    }

    /** Largest image that fits the STM32F407's flash. */
    public static final long FLASH_SIZE = 1024L * 1024L;

    /**
     * Why a file can't be written as a raw image to the start of flash, or null if it can. DFU writes the
     * bytes as they are, so an .elf or .hex would leave a board that only the BOOT0 jumper recovers.
     * A raw image starts with the vector table: the initial stack pointer in RAM and the reset handler
     * (a Thumb address) in flash.
     */
    public static String rawImageProblem(Path image) throws IOException {
        String name = image.getFileName().toString().toLowerCase(Locale.ROOT);
        if (name.endsWith(".elf") || name.endsWith(".hex") || name.endsWith(".axf")) {
            return "it is an ." + name.substring(name.lastIndexOf('.') + 1) + " file; only a raw .bin image can be flashed";
        }
        long size = Files.size(image);
        if (size < 8) return "it is too small to be a firmware image";
        if (size > FLASH_SIZE) return "it is larger than the PLC's flash";
        byte[] head = new byte[8];
        try (InputStream in = Files.newInputStream(image)) {
            if (in.readNBytes(head, 0, 8) != 8) return "it is too small to be a firmware image";
        }
        if (head[0] == 0x7F && head[1] == 'E' && head[2] == 'L' && head[3] == 'F') {
            return "it is an ELF file; only a raw .bin image can be flashed";
        }
        if (head[0] == ':') return "it is an Intel HEX file; only a raw .bin image can be flashed";
        long sp = le32(head, 0);
        long reset = le32(head, 4);
        boolean spInRam = (sp >= 0x20000000L && sp <= 0x20020000L) || (sp >= 0x10000000L && sp <= 0x10010000L);
        boolean resetInFlash = reset >= FLASH_BASE && reset < FLASH_BASE + FLASH_SIZE && (reset & 1) == 1;
        if (!spInRam || !resetInFlash) return "it does not start with an STM32 vector table, so it is not a raw firmware image";
        if (!name.endsWith(".bin")) return "only .bin files can be flashed";
        return null;
    }

    private static long le32(byte[] b, int off) {
        return (b[off] & 0xFFL) | (b[off + 1] & 0xFFL) << 8 | (b[off + 2] & 0xFFL) << 16 | (b[off + 3] & 0xFFL) << 24;
    }

    /** The MARAFW tag of a firmware image, or null if the file has none (older or foreign images). */
    public static FirmwareTag readTag(Path image) throws IOException {
        byte[] data = Files.readAllBytes(image);
        Matcher m = FW_TAG.matcher(new String(data, StandardCharsets.ISO_8859_1));
        if (!m.find()) return null;
        return new FirmwareTag(m.group(1), Integer.parseInt(m.group(2), 16));
    }
}
