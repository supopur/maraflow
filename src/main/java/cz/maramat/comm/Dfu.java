package cz.maramat.comm;

import java.io.IOException;
import java.io.InputStream;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitOption;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.CodeSource;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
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

    /** Device presence reported by a DFU tool's listing. */
    public enum Status { ATTACHED, NO_PERMISSION, ABSENT }

    /** Result of probing candidate DFU tools for the STM32 bootloader. */
    public record Probe(Status status, String tool) {
        public static final Probe ABSENT = new Probe(Status.ABSENT, null);
    }

    private Dfu() {}

    public static boolean isStm32Cli(String tool) {
        return tool.toLowerCase(Locale.ROOT).contains("stm32_programmer_cli");
    }

    /** Bundled {@code dfu-util} folder next to MaraFlow's JAR, or null in dev/unpacked runs. */
    static Path bundledDir() {
        try {
            CodeSource cs = Dfu.class.getProtectionDomain().getCodeSource();
            if (cs == null) return null;
            URL loc = cs.getLocation();
            if (loc == null || !"file".equalsIgnoreCase(loc.getProtocol())) return null;
            Path codePath = Path.of(loc.toURI());
            if (Files.isDirectory(codePath)) return null;
            Path parent = codePath.getParent();
            return parent != null ? parent.resolve("dfu-util") : null;
        } catch (SecurityException | URISyntaxException | IllegalArgumentException e) {
            return null;
        }
    }

    /** Ordered, deduplicated DFU tool candidates on this machine (bundled, PATH, known installs). */
    public static List<String> detectTools() {
        String osName = System.getProperty("os.name", "");
        Map<String, String> env = System.getenv();
        List<String> base = candidateTools(
                osName,
                env.get("PATH"),
                System.getProperty("user.home"),
                env,
                bundledDir(),
                p -> Files.isRegularFile(p) && Files.isExecutable(p));
        if (!osName.toLowerCase(Locale.ROOT).contains("win")) {
            return base;
        }
        List<String> result = new ArrayList<>(base);
        Set<String> seen = new LinkedHashSet<>();
        for (String c : result) {
            seen.add(c.toLowerCase(Locale.ROOT));
        }
        for (String root : windowsRoots(env)) {
            Path stDir = Path.of(joinPath(true, root, "STMicroelectronics"));
            if (!Files.isDirectory(stDir)) continue;
            findWindowsStmCli(stDir, path -> {
                String s = path.toString();
                if (seen.add(s.toLowerCase(Locale.ROOT))) {
                    result.add(s);
                }
            });
        }
        return List.copyOf(result);
    }

    /**
     * Pure candidate-tool selection for unit tests: bundled dfu-util, dfu-util on PATH,
     * STM32_Programmer_CLI on PATH, then OS-specific install locations, deduplicated.
     */
    static List<String> candidateTools(String osName, String pathEnv, String userHome,
                                       Map<String, String> env, Path bundledDir,
                                       Predicate<Path> isExecutable) {
        String os = osName == null ? "" : osName.toLowerCase(Locale.ROOT);
        boolean win = os.contains("win");
        boolean mac = !win && os.contains("mac");
        String dfuName = win ? "dfu-util.exe" : "dfu-util";
        String stmName = win ? "STM32_Programmer_CLI.exe" : "STM32_Programmer_CLI";

        List<Path> raw = new ArrayList<>();
        if (bundledDir != null) {
            raw.add(Path.of(joinPath(win, bundledDir.toString(), dfuName)));
        }

        List<String> pathDirs = splitPathEnv(pathEnv, win);
        for (String dir : pathDirs) {
            raw.add(Path.of(joinPath(win, dir, dfuName)));
        }
        for (String dir : pathDirs) {
            raw.add(Path.of(joinPath(win, dir, stmName)));
        }

        if (win) {
            for (String root : windowsRoots(env)) {
                raw.add(Path.of(joinPath(true, root,
                        "STMicroelectronics", "STM32Cube", "STM32CubeProgrammer", "bin", stmName)));
            }
        } else if (mac) {
            raw.add(Path.of("/opt/homebrew/bin/dfu-util"));
            raw.add(Path.of("/usr/local/bin/dfu-util"));
            raw.add(Path.of("/Applications/STMicroelectronics/STM32Cube/STM32CubeProgrammer/STM32CubeProgrammer.app/Contents/MacOs/bin/STM32_Programmer_CLI"));
            raw.add(Path.of("/Applications/STMicroelectronics/STM32Cube/STM32CubeProgrammer/STM32CubeProgrammer.app/Contents/Resources/bin/STM32_Programmer_CLI"));
        } else {
            raw.add(Path.of("/usr/bin/dfu-util"));
            raw.add(Path.of("/usr/local/bin/dfu-util"));
            if (userHome != null && !userHome.isBlank()) {
                raw.add(Path.of(joinPath(false, userHome.trim(),
                        "STMicroelectronics", "STM32Cube", "STM32CubeProgrammer", "bin", "STM32_Programmer_CLI")));
            }
            raw.add(Path.of("/usr/local/STMicroelectronics/STM32Cube/STM32CubeProgrammer/bin/STM32_Programmer_CLI"));
            raw.add(Path.of("/opt/st/stm32cubeprogrammer/bin/STM32_Programmer_CLI"));
        }

        List<String> result = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (Path p : raw) {
            Path norm = p.normalize();
            String str = norm.toString();
            String key = win ? str.toLowerCase(Locale.ROOT) : str;
            if (seen.contains(key)) continue;
            if (isExecutable.test(norm)) {
                seen.add(key);
                result.add(str);
            }
        }
        return List.copyOf(result);
    }

    private static List<String> splitPathEnv(String pathEnv, boolean win) {
        if (pathEnv == null || pathEnv.isBlank()) return List.of();
        String sep = win ? ";" : ":";
        List<String> dirs = new ArrayList<>();
        for (String entry : pathEnv.split(Pattern.quote(sep))) {
            String d = entry.trim();
            if (win && d.length() >= 2 && d.startsWith("\"") && d.endsWith("\"")) {
                d = d.substring(1, d.length() - 1).trim();
            }
            if (!d.isEmpty()) dirs.add(d);
        }
        return dirs;
    }

    private static List<String> windowsRoots(Map<String, String> env) {
        if (env == null || env.isEmpty()) return List.of();
        List<String> roots = new ArrayList<>();
        String pf = envGetIgnoreCase(env, "ProgramFiles");
        if (pf != null && !pf.isBlank()) roots.add(pf.trim());
        String pf86 = envGetIgnoreCase(env, "ProgramFiles(x86)");
        if (pf86 != null && !pf86.isBlank()) roots.add(pf86.trim());
        String local = envGetIgnoreCase(env, "LOCALAPPDATA");
        if (local != null && !local.isBlank()) roots.add(joinPath(true, local.trim(), "Programs"));
        return roots;
    }

    private static String envGetIgnoreCase(Map<String, String> env, String key) {
        String exact = env.get(key);
        if (exact != null) return exact;
        for (Map.Entry<String, String> e : env.entrySet()) {
            if (e.getKey() != null && e.getKey().equalsIgnoreCase(key)) return e.getValue();
        }
        return null;
    }

    private static String joinPath(boolean win, String base, String... parts) {
        String sep = base.startsWith("/") ? "/" : (win ? "\\" : "/");
        StringBuilder sb = new StringBuilder(base);
        while (sb.length() > 1 && (sb.charAt(sb.length() - 1) == '/' || sb.charAt(sb.length() - 1) == '\\')) {
            sb.setLength(sb.length() - 1);
        }
        for (String part : parts) {
            if (!sb.isEmpty() && sb.charAt(sb.length() - 1) != '/' && sb.charAt(sb.length() - 1) != '\\') {
                sb.append(sep);
            }
            sb.append(part);
        }
        return sb.toString();
    }

    private static void findWindowsStmCli(Path stDir, java.util.function.Consumer<Path> onMatch) {
        try {
            Files.walkFileTree(stDir, EnumSet.noneOf(FileVisitOption.class), 5, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                    Path name = file.getFileName();
                    if (name != null && name.toString().equalsIgnoreCase("STM32_Programmer_CLI.exe")
                            && Files.isRegularFile(file) && Files.isExecutable(file)) {
                        onMatch.accept(file.normalize());
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFileFailed(Path file, IOException exc) {
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException | SecurityException ignored) {}
    }

    /** First detected DFU tool, or null. */
    public static String detectTool() {
        List<String> tools = detectTools();
        return tools.isEmpty() ? null : tools.get(0);
    }

    public static String installHint() {
        return "The bundled DFU tool is missing. Reinstalling MaraFlow restores it; "
                + "dfu-util or STM32CubeProgrammer installed separately also work.";
    }

    public static String linuxUdevHint() {
        return "Linux USB permissions prevent opening the STM32 bootloader (" + DFU_VID_PID + ").\n"
                + "Create /etc/udev/rules.d/50-stm32-dfu.rules with this line:\n"
                + "SUBSYSTEM==\"usb\", ATTR{idVendor}==\"0483\", ATTR{idProduct}==\"df11\", MODE=\"0666\", TAG+=\"uaccess\"\n"
                + "Then run: sudo udevadm control --reload-rules\n"
                + "Unplug and replug the USB cable, then click Flash again.";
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

    /** Interprets a tool's listing output as attached, permission-denied (Linux dfu-util), or absent. */
    public static Status listingStatus(String tool, String listOutput) {
        if (listOutput == null) return Status.ABSENT;
        if (deviceListed(tool, listOutput)) return Status.ATTACHED;
        if (!isStm32Cli(tool)) {
            String lower = listOutput.toLowerCase(Locale.ROOT);
            if (lower.contains(DFU_VID_PID)
                    && (lower.contains("cannot open dfu device") || lower.contains("libusb_error_access"))) {
                return Status.NO_PERMISSION;
            }
        }
        return Status.ABSENT;
    }

    /** Probes candidate tools in order and returns the first one that sees the device, or NO_PERMISSION/ABSENT. */
    public static Probe probe(List<String> tools) {
        if (tools == null || tools.isEmpty()) return Probe.ABSENT;
        String noPermTool = null;
        for (String tool : tools) {
            Status status = listingStatus(tool, runListing(tool));
            if (status == Status.ATTACHED) return new Probe(Status.ATTACHED, tool);
            if (status == Status.NO_PERMISSION && noPermTool == null) noPermTool = tool;
        }
        return noPermTool != null ? new Probe(Status.NO_PERMISSION, noPermTool) : Probe.ABSENT;
    }

    /** Runs the tool's listing (a few seconds at most) and reports whether the DFU device is attached. */
    public static boolean deviceAttached(String tool) {
        return listingStatus(tool, runListing(tool)) == Status.ATTACHED;
    }

    private static String runListing(String tool) {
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
                return "";
            }
            reader.join(500);
            byte[] out = holder[0] != null ? holder[0] : new byte[0];
            return new String(out, StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "";
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return "";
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
