package cz.maramat.comm;

import cz.maramat.model.MqttConfig;
import cz.maramat.model.UnitConfigExt;
import cz.maramat.vm.NativeMaraVm;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.Closeable;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.IntConsumer;

// Java client for MaraProt v1 (USB CDC, TCP/IP, RS-485).
public final class MaraProtClient implements Closeable {

    public static final int MAGIC_0 = 0x4D;
    public static final int MAGIC_1 = 0x50;
    public static final int VERSION_1 = 0x10;
    public static final int FLAG_RESPONSE = 0x01;
    public static final int FLAG_ERROR = 0x02;
    public static final int FLAG_ENCRYPTED = 0x04;
    public static final int FLAG_MAC = 0x08;
    public static final int HEADER_BYTES = 10;
    public static final int CRC_BYTES = 2;
    public static final int MAX_PAYLOAD_BYTES = 520;
    public static final int V2_CTR_BYTES = 4;
    public static final int V2_TAG_BYTES = 16;
    public static final int V2_OVERHEAD_BYTES = V2_CTR_BYTES + V2_TAG_BYTES;
    public static final int V2_MAX_PLAINTEXT_BYTES = MAX_PAYLOAD_BYTES - V2_OVERHEAD_BYTES;
    public static final int V2_FRAMING_LEGACY = 0;
    public static final int V2_FRAMING_V2 = 1;
    public static final int CRYPT_DIR_REQ = 0x01;
    public static final int CRYPT_DIR_RESP = 0x02;

    public static final int CAP_MAC_FRAMING = 0x00000001;
    public static final int CAP_UNIT_CFG_EXT = 0x00000002;
    public static final int CAP_HTTP_ADMIN = 0x00000004;

    public static final int TRANSPORT_USB_CDC = 0;
    public static final int TRANSPORT_TCP_IP = 1;
    public static final int TRANSPORT_RS485 = 2;

    private static final byte[] LABEL_MAC_V2 = "MaraProt mac v2".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] LABEL_ENC_V2 = "MaraProt enc v2".getBytes(StandardCharsets.US_ASCII);

    public static final int OP_PING = 0x01;
    public static final int OP_GET_INFO = 0x02;
    public static final int OP_AUTH_CHALLENGE = 0x03;
    public static final int OP_AUTH_VERIFY = 0x04;
    public static final int OP_VM_STATUS = 0x10;
    public static final int OP_VM_CONTROL = 0x11;
    public static final int OP_VM_UPLOAD_BEGIN = 0x20;
    public static final int OP_VM_UPLOAD_CHUNK = 0x21;
    public static final int OP_VM_UPLOAD_COMMIT = 0x22;
    public static final int OP_WATCH_SUBSCRIBE = 0x30;
    public static final int OP_WATCH_POLL = 0x31;
    public static final int OP_SLOT_READ_BATCH = 0x32;
    public static final int OP_SLOT_WRITE_BATCH = 0x33;
    public static final int OP_RTC_GET = 0x40;
    public static final int OP_RTC_SET = 0x41;
    public static final int OP_ONEWIRE_SCAN = 0x50;
    public static final int OP_UNIT_CONFIG_GET = 0x51;
    public static final int OP_UNIT_CONFIG_SET = 0x52;
    public static final int OP_MODBUS_MAP_GET = 0x53;
    public static final int OP_MODBUS_MAP_SET = 0x54;
    public static final int OP_MQTT_CONFIG_GET = 0x55;
    public static final int OP_MQTT_CONFIG_SET = 0x56;
    public static final int OP_MQTT_MAP_GET = 0x57;
    public static final int OP_MQTT_MAP_SET = 0x58;
    public static final int OP_UNIT_CONFIG_EXT_GET = 0x59;
    public static final int OP_UNIT_CONFIG_EXT_SET = 0x5A;
    public static final int OP_FW_ENTER_ROM_DFU = 0xF3;

    public static final int CTRL_STOP = 0;
    public static final int CTRL_START = 1;
    public static final int CTRL_PAUSE = 2;
    public static final int CTRL_ESTOP_RESET = 5;
    public static final int CTRL_CLEAR_FAULT = 6;

    public record PlcInfo(
            int protoVersion, int modelId, int fwVersion, int transportKind,
            int maxMtuBytes, int vmState, int activeProgCrc32, int projectHash, String modelName,
            int capabilities
    ) {
        public PlcInfo(int protoVersion, int modelId, int fwVersion, int transportKind,
                       int maxMtuBytes, int vmState, int activeProgCrc32, int projectHash, String modelName) {
            this(protoVersion, modelId, fwVersion, transportKind, maxMtuBytes, vmState, activeProgCrc32, projectHash, modelName, 0);
        }

        public boolean supportsMacFraming() {
            return (capabilities & CAP_MAC_FRAMING) != 0;
        }

        public boolean supportsUnitConfigExt() {
            return (capabilities & CAP_UNIT_CFG_EXT) != 0;
        }

        public boolean supportsHttpAdmin() {
            return (capabilities & CAP_HTTP_ADMIN) != 0;
        }
    }

    public record VmStatus(
            int runState, boolean estopActive, int estopMask, long scanCount,
            int[] threadActualUs, int lastFaultCode, int lastFaultPc
    ) {}

    public record WatchUpdate(
            int newEpoch, int vmState, boolean estopActive, Map<Integer, byte[]> changedSlots
    ) {}

    private final MaraTransport transport;
    private final int stationId;
    private int nextSeqId = 1;
    private PlcInfo lastInfo;
    private byte[] sessionKey;
    private boolean encryptEnabled = false;
    private byte[] v2MacKey;
    private byte[] v2EncKey;
    private boolean v2Active = false;
    private long v2NextCtr = 1L;
    private String lastAuthPassword;

    public MaraProtClient(MaraTransport transport, int stationId) {
        this.transport = transport;
        this.stationId = stationId & 0xFF;
    }

    public void connect() throws IOException {
        transport.open();
        this.lastInfo = null;
        this.sessionKey = null;
        this.encryptEnabled = false;
        this.v2MacKey = null;
        this.v2EncKey = null;
        this.v2Active = false;
        this.v2NextCtr = 1L;
        this.lastAuthPassword = null;
    }

    public synchronized PlcInfo getCachedInfo() {
        return lastInfo;
    }

    public synchronized boolean isV2Active() {
        return v2Active;
    }

    public synchronized long getV2NextCtr() {
        return v2NextCtr;
    }

    synchronized void setV2NextCtrForTest(long ctr) {
        this.v2NextCtr = ctr;
    }

    public synchronized void updateStoredPassword(String password) {
        if (this.lastAuthPassword != null) {
            this.lastAuthPassword = (password == null) ? "" : password;
        }
    }

    public synchronized int maxPlaintextBytes() {
        int mtu = (lastInfo != null && lastInfo.maxMtuBytes() > 0)
                ? Math.min(lastInfo.maxMtuBytes(), MAX_PAYLOAD_BYTES)
                : MAX_PAYLOAD_BYTES;
        if (v2Active) {
            return Math.max(0, Math.min(mtu, MAX_PAYLOAD_BYTES) - V2_OVERHEAD_BYTES);
        }
        return mtu;
    }

    public synchronized void authenticate(String password) throws IOException {
        if (lastInfo == null) {
            getInfo();
        }
        byte[] chalResp = transceive(OP_AUTH_CHALLENGE, new byte[0], 1000, false, false);
        if (chalResp.length < 17) {
            throw new IOException("Invalid AUTH_CHALLENGE response");
        }
        boolean authRequired = chalResp[0] != 0;
        byte[] challenge = new byte[16];
        System.arraycopy(chalResp, 1, challenge, 0, 16);
        if (!authRequired) {
            this.sessionKey = null;
            this.encryptEnabled = false;
            this.v2MacKey = null;
            this.v2EncKey = null;
            this.v2Active = false;
            this.v2NextCtr = 1L;
            this.lastAuthPassword = null;
            return;
        }
        String pw = (password == null) ? "" : password;
        byte[] pwBytes = pw.getBytes(StandardCharsets.UTF_8);
        byte[] key = sha256Two(pwBytes, challenge);
        byte[] proof = sha256Two(key, challenge);
        boolean requestV2 = (lastInfo != null && lastInfo.supportsMacFraming());
        byte[] verifyReq;
        if (requestV2) {
            verifyReq = new byte[33];
            System.arraycopy(proof, 0, verifyReq, 0, 32);
            verifyReq[32] = (byte) V2_FRAMING_V2;
        } else {
            verifyReq = proof;
        }
        byte[] verifyResp = transceive(OP_AUTH_VERIFY, verifyReq, 1000, false, false);
        if (verifyResp.length < 1 || verifyResp[0] == 0) {
            throw new IOException("Authentication rejected by PLC");
        }
        this.sessionKey = key;
        this.lastAuthPassword = pw;
        if (requestV2 && verifyResp.length >= 2 && (verifyResp[1] & 0xFF) == V2_FRAMING_V2) {
            this.v2MacKey = deriveMacKeyV2(key);
            this.v2EncKey = deriveEncKeyV2(key);
            this.v2Active = true;
            this.encryptEnabled = false;
            this.v2NextCtr = 1L;
        } else {
            this.v2MacKey = null;
            this.v2EncKey = null;
            this.v2Active = false;
            this.encryptEnabled = true;
            this.v2NextCtr = 1L;
        }
    }

    @Override
    public void close() throws IOException {
        transport.close();
    }

    public synchronized long ping(int echoVal) throws IOException {
        byte[] req = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(echoVal).array();
        byte[] resp = transceive(OP_PING, req, 1000);
        if (resp.length < 8) throw new IOException("Invalid PING response");
        return Integer.toUnsignedLong(ByteBuffer.wrap(resp).order(ByteOrder.LITTLE_ENDIAN).getInt(4));
    }

    public synchronized PlcInfo getInfo() throws IOException {
        byte[] resp = transceive(OP_GET_INFO, new byte[0], 1000);
        if (resp.length < 44) throw new IOException("Invalid GET_INFO response");
        ByteBuffer bb = ByteBuffer.wrap(resp).order(ByteOrder.LITTLE_ENDIAN);
        int protoVer = bb.getShort(0) & 0xFFFF;
        int modelId = bb.getShort(2) & 0xFFFF;
        int fwVer = bb.getInt(4);
        int trKind = bb.get(8) & 0xFF;
        int maxMtu = bb.getShort(9) & 0xFFFF;
        int vmState = bb.get(11) & 0xFF;
        int progCrc = bb.getInt(12);
        int projHash = bb.getInt(16);
        int nameLen = 0;
        while (nameLen < 24 && resp[20 + nameLen] != 0) nameLen++;
        String modelName = new String(resp, 20, nameLen, StandardCharsets.US_ASCII);
        int capabilities = (resp.length >= 48) ? bb.getInt(44) : 0;
        PlcInfo info = new PlcInfo(protoVer, modelId, fwVer, trKind, maxMtu, vmState, progCrc, projHash, modelName, capabilities);
        this.lastInfo = info;
        return info;
    }

    public synchronized VmStatus getVmStatus() throws IOException {
        byte[] resp = transceive(OP_VM_STATUS, new byte[0], 1000);
        if (resp.length < 32) throw new IOException("Invalid VM_STATUS response");
        ByteBuffer bb = ByteBuffer.wrap(resp).order(ByteOrder.LITTLE_ENDIAN);
        int runState = bb.get(0) & 0xFF;
        boolean estop = (bb.get(1) & 0xFF) != 0;
        int estopMask = bb.getShort(2) & 0xFFFF;
        long scanCount = Integer.toUnsignedLong(bb.getInt(4));
        int[] tUs = new int[6];
        for (int i = 0; i < 5; i++) {
            tUs[i + 1] = bb.getInt(8 + (i * 4));
        }
        int faultCode = bb.getShort(28) & 0xFFFF;
        int faultPc = bb.getShort(30) & 0xFFFF;
        return new VmStatus(runState, estop, estopMask, scanCount, tUs, faultCode, faultPc);
    }

    public synchronized void controlVm(int action) throws IOException {
        transceive(OP_VM_CONTROL, new byte[]{(byte) action}, 1000);
    }

    public synchronized void uploadImage(byte[] image, boolean autoStart, IntConsumer progressPct) throws IOException {
        int fullCrc = NativeMaraVm.calcCrc32(image, 0, image.length);
        ByteBuffer beginReq = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(image.length)
                .putInt(fullCrc)
                .putInt(0);
        byte[] beginResp = transceive(OP_VM_UPLOAD_BEGIN, beginReq.array(), 2000);
        int maxChunk = Math.max(64, ByteBuffer.wrap(beginResp).order(ByteOrder.LITTLE_ENDIAN).getShort(0) & 0xFFFF);

        int offset = 0;
        try {
            while (offset < image.length) {
                int chunkLen = Math.min(maxChunk, image.length - offset);
                ByteBuffer chunkReq = ByteBuffer.allocate(4 + chunkLen).order(ByteOrder.LITTLE_ENDIAN);
                chunkReq.putInt(offset);
                chunkReq.put(image, offset, chunkLen);
                byte[] reqArr = chunkReq.array();
                IOException lastErr = null;
                for (int attempt = 0; attempt < 3; attempt++) {
                    try {
                        transceive(OP_VM_UPLOAD_CHUNK, reqArr, 3000);
                        lastErr = null;
                        break;
                    } catch (IOException ex) {
                        lastErr = ex;
                    }
                }
                if (lastErr != null) throw lastErr;
                offset += chunkLen;
                if (progressPct != null) {
                    progressPct.accept((int) ((offset * 100L) / image.length));
                }
            }
            transceive(OP_VM_UPLOAD_COMMIT, new byte[]{(byte) (autoStart ? 1 : 0)}, 3000);
        } catch (IOException ex) {
            throw new IOException(ex.getMessage() + " (the PLC is now STOPPED with no valid program until an upload succeeds)", ex);
        }
    }

    public synchronized int watchSubscribe(int[] slotIds) throws IOException {
        final int maxTotalSlots = 256; // firmware PROT_MAX_WATCH_SLOTS
        int maxPlain = maxPlaintextBytes();
        int maxSlotsPerChunk = Math.max(1, (maxPlain - 3) / 2);
        if (!v2Active) {
            maxSlotsPerChunk = Math.min(250, maxSlotsPerChunk); // legacy 3 + 250*2 = 503 B <= 520 B
        }
        int total = Math.min(slotIds.length, maxTotalSlots);
        int epoch = 1;
        int offset = 0;
        do {
            int count = Math.min(maxSlotsPerChunk, total - offset);
            ByteBuffer req = ByteBuffer.allocate(3 + (count * 2)).order(ByteOrder.LITTLE_ENDIAN);
            req.put((byte) (offset == 0 ? 0 : 1));
            req.putShort((short) count);
            for (int i = 0; i < count; i++) {
                req.putShort((short) slotIds[offset + i]);
            }
            byte[] resp = transceive(OP_WATCH_SUBSCRIBE, req.array(), 1000);
            epoch = ByteBuffer.wrap(resp).order(ByteOrder.LITTLE_ENDIAN).getShort(2) & 0xFFFF;
            offset += count;
        } while (offset < total);
        return epoch;
    }

    /** Reads arbitrary VM slots in chunks sized to stay within the active framing plaintext limit. */
    public synchronized Map<Integer, byte[]> readSlotBatch(int[] slotIds) throws IOException {
        Map<Integer, byte[]> result = new LinkedHashMap<>();
        if (slotIds == null || slotIds.length == 0) {
            return result;
        }
        int maxPlain = maxPlaintextBytes();
        int maxReqSlots = Math.max(1, (maxPlain - 2) / 2);
        int offset = 0;
        while (offset < slotIds.length) {
            int count = Math.min(maxReqSlots, slotIds.length - offset);
            ByteBuffer req = ByteBuffer.allocate(2 + (count * 2)).order(ByteOrder.LITTLE_ENDIAN);
            req.putShort((short) count);
            for (int i = 0; i < count; i++) {
                req.putShort((short) slotIds[offset + i]);
            }
            byte[] resp = transceive(OP_SLOT_READ_BATCH, req.array(), 1000);
            if (resp.length < 2) {
                throw new IOException("Invalid SLOT_READ_BATCH response");
            }
            ByteBuffer bb = ByteBuffer.wrap(resp).order(ByteOrder.LITTLE_ENDIAN);
            int emitted = bb.getShort(0) & 0xFFFF;
            int pos = 2;
            int parsed = 0;
            for (int i = 0; i < emitted && pos + 2 <= resp.length; i++) {
                int slotId = bb.getShort(pos) & 0xFFFF;
                pos += 2;
                int sz = NativeMaraVm.getSlotSize(slotId);
                if (sz <= 0 || pos + sz > resp.length) break;
                byte[] val = new byte[sz];
                System.arraycopy(resp, pos, val, 0, sz);
                result.put(slotId, val);
                pos += sz;
                parsed++;
            }
            if (parsed == 0) {
                break;
            }
            offset += parsed;
        }
        return result;
    }

    public synchronized WatchUpdate watchPoll(int ackEpoch) throws IOException {
        ByteBuffer req = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN);
        req.putShort((short) ackEpoch);
        req.putShort((short) 512);
        byte[] resp = transceive(OP_WATCH_POLL, req.array(), 1000);
        ByteBuffer bb = ByteBuffer.wrap(resp).order(ByteOrder.LITTLE_ENDIAN);
        int newEpoch = bb.getShort(0) & 0xFFFF;
        int vmState = bb.get(2) & 0xFF;
        boolean estop = bb.get(3) != 0;
        int count = bb.getShort(4) & 0xFFFF;

        Map<Integer, byte[]> changed = new LinkedHashMap<>();
        int pos = 6;
        for (int i = 0; i < count && pos + 2 <= resp.length; i++) {
            int slotId = bb.getShort(pos) & 0xFFFF;
            pos += 2;
            int sz = NativeMaraVm.getSlotSize(slotId);
            if (sz <= 0 || pos + sz > resp.length) break;
            byte[] val = new byte[sz];
            System.arraycopy(resp, pos, val, 0, sz);
            changed.put(slotId, val);
            pos += sz;
        }
        return new WatchUpdate(newEpoch, vmState, estop, changed);
    }

    public synchronized long getRtcUnixSec() throws IOException {
        byte[] resp = transceive(OP_RTC_GET, new byte[0], 1000);
        return ByteBuffer.wrap(resp).order(ByteOrder.LITTLE_ENDIAN).getLong(0);
    }

    public synchronized void setRtcUnixSec(long unixSec) throws IOException {
        ByteBuffer req = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(unixSec);
        transceive(OP_RTC_SET, req.array(), 1000);
    }

    public synchronized void enterRomDfu() throws IOException {
        byte[] req = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(0xDF00B007).array();
        transceive(OP_FW_ENTER_ROM_DFU, req, 1000);
    }

    public synchronized java.util.List<String> scanOneWireBus(int dioPin) throws IOException {
        byte[] resp = transceive(OP_ONEWIRE_SCAN, new byte[]{(byte) (dioPin & 0xFF)}, 2500);
        java.util.List<String> roms = new java.util.ArrayList<>();
        if (resp.length < 1) return roms;
        int count = resp[0] & 0xFF;
        for (int i = 0; i < count && (1 + (i * 8) + 8) <= resp.length; i++) {
            int off = 1 + (i * 8);
            StringBuilder sb = new StringBuilder();
            sb.append(String.format("%02X-", resp[off] & 0xFF));
            for (int b = 1; b < 8; b++) {
                sb.append(String.format("%02X", resp[off + b] & 0xFF));
            }
            roms.add(sb.toString());
        }
        return roms;
    }

    public synchronized void readUnitConfig(cz.maramat.model.UnitConfig cfg) throws IOException {
        byte[] resp = transceive(OP_UNIT_CONFIG_GET, new byte[0], 1500);
        if (resp.length < 48) throw new IOException("Invalid UNIT_CONFIG_GET response");
        int nLen = 0;
        while (nLen < 16 && resp[nLen] != 0) nLen++;
        cfg.setUnitName(new String(resp, 0, nLen, StandardCharsets.UTF_8));
        cfg.setStationId(resp[16] & 0xFF);
        cfg.setIpMode(resp[17] == 1 ? cz.maramat.model.UnitConfig.IpMode.STATIC : cz.maramat.model.UnitConfig.IpMode.DHCP);
        cfg.setStaticIp(formatIpv4(resp, 18));
        cfg.setSubnetMask(formatIpv4(resp, 22));
        cfg.setGateway(formatIpv4(resp, 26));
        int port = (resp[30] & 0xFF) | ((resp[31] & 0xFF) << 8);
        cfg.setTcpPort(port);
        cfg.setRunOutputPin(decodeDoPin(resp[32] & 0xFF));
        cfg.setFaultOutputPin(decodeDoPin(resp[33] & 0xFF));
        cfg.setEstopOutputPin(decodeDoPin(resp[34] & 0xFF));
        cfg.setBootMode(resp[35] == 1 ? cz.maramat.model.UnitConfig.BootMode.BOOT_TO_STOP : cz.maramat.model.UnitConfig.BootMode.AUTO_RUN);
        cfg.setSafeOutputsOnStop(resp[36] != 0);
        cfg.setWatchdogEnabled(resp[37] != 0);
        if (resp.length >= 50) {
            int modeOrd = resp[48] & 0xFF;
            cz.maramat.model.UnitConfig.Rs485Mode[] modes = cz.maramat.model.UnitConfig.Rs485Mode.values();
            cfg.setRs485Mode((modeOrd >= 0 && modeOrd < modes.length) ? modes[modeOrd] : cz.maramat.model.UnitConfig.Rs485Mode.MARAPROT);
            cfg.setRs485BaudIndex(resp[49] & 0xFF);
        }
        if (resp.length >= 84) {
            cfg.setNtpEnabled(resp[50] != 0);
            int ntpLen = 0;
            while (ntpLen < 32 && resp[51 + ntpLen] != 0) ntpLen++;
            cfg.setNtpServer(new String(resp, 51, ntpLen, StandardCharsets.UTF_8));
        }
    }

    public synchronized void writeUnitConfig(cz.maramat.model.UnitConfig cfg) throws IOException {
        byte[] req = new byte[84];
        byte[] nameBytes = cfg.getUnitName().getBytes(StandardCharsets.UTF_8);
        System.arraycopy(nameBytes, 0, req, 0, Math.min(nameBytes.length, 15));
        req[16] = (byte) (cfg.getStationId() & 0xFF);
        req[17] = (byte) (cfg.getIpMode() == cz.maramat.model.UnitConfig.IpMode.STATIC ? 1 : 0);
        writeIpv4(cfg.getStaticIp(), req, 18);
        writeIpv4(cfg.getSubnetMask(), req, 22);
        writeIpv4(cfg.getGateway(), req, 26);
        req[30] = (byte) (cfg.getTcpPort() & 0xFF);
        req[31] = (byte) ((cfg.getTcpPort() >>> 8) & 0xFF);
        req[32] = (byte) encodeDoPin(cfg.getRunOutputPin());
        req[33] = (byte) encodeDoPin(cfg.getFaultOutputPin());
        req[34] = (byte) encodeDoPin(cfg.getEstopOutputPin());
        req[35] = (byte) (cfg.getBootMode() == cz.maramat.model.UnitConfig.BootMode.BOOT_TO_STOP ? 1 : 0);
        req[36] = (byte) (cfg.isSafeOutputsOnStop() ? 1 : 0);
        req[37] = (byte) (cfg.isWatchdogEnabled() ? 1 : 0);
        if (cfg.isPasswordChangeRequested()) {
            String pw = cfg.getAccessPassword();
            if (pw != null && !pw.isEmpty() && !cfg.isClearPasswordRequested()) {
                String trunc = cz.maramat.model.MqttConfig.truncateUtf8(pw, 10);
                byte[] pwBytes = trunc.getBytes(StandardCharsets.UTF_8);
                System.arraycopy(pwBytes, 0, req, 38, pwBytes.length);
            } else {
                req[83] = 0x01; // Explicit clearPassword flag
            }
        }
        req[48] = (byte) (cfg.getRs485Mode().ordinal() & 0xFF);
        req[49] = (byte) (cfg.getRs485BaudIndex() & 0xFF);
        req[50] = (byte) (cfg.isNtpEnabled() ? 1 : 0);
        byte[] ntpBytes = cfg.getNtpServer().getBytes(StandardCharsets.UTF_8);
        System.arraycopy(ntpBytes, 0, req, 51, Math.min(ntpBytes.length, 31));
        transceive(OP_UNIT_CONFIG_SET, req, 1500);
        if (cfg.isPasswordChangeRequested()) {
            String newPw = (cfg.isClearPasswordRequested() || cfg.getAccessPassword() == null || cfg.getAccessPassword().isEmpty())
                    ? ""
                    : MqttConfig.truncateUtf8(cfg.getAccessPassword(), UnitConfigExt.LEGACY_MAX_PASSWORD_BYTES);
            updateStoredPassword(newPw);
        }
        Arrays.fill(req, (byte) 0);
    }

    /** Reads extended unit configuration (opcode 0x59, 64-byte layout). */
    public synchronized void readUnitConfigExt(UnitConfigExt ext) throws IOException {
        byte[] resp = transceive(OP_UNIT_CONFIG_EXT_GET, new byte[0], 1500);
        if (resp.length < UnitConfigExt.WIRE_BYTES) {
            throw new IOException("Invalid UNIT_CONFIG_EXT_GET response");
        }
        try {
            ext.decodeGetResponse(resp);
        } catch (IllegalArgumentException ex) {
            throw new IOException(ex.getMessage(), ex);
        }
    }

    /** Writes changed extended unit configuration fields (opcode 0x5A, 64-byte layout). */
    public synchronized void writeUnitConfigExt(UnitConfigExt ext) throws IOException {
        if (ext == null || ext.getPendingSetFlags() == 0) {
            return;
        }
        byte[] req = ext.encodeSetRequest();
        try {
            transceive(OP_UNIT_CONFIG_EXT_SET, req, 1500);
        } finally {
            Arrays.fill(req, (byte) 0);
        }
        int flags = ext.getPendingSetFlags();
        if ((flags & UnitConfigExt.FLAG_SET_PW) != 0) {
            String newPw = ext.getPendingAdminPassword() == null ? "" : ext.getPendingAdminPassword();
            ext.setAdminPasswordSetOnUnit(!newPw.isEmpty());
            updateStoredPassword(newPw);
        }
        if ((flags & UnitConfigExt.FLAG_SET_PIN) != 0) {
            String newPin = ext.getPendingOperatorPin() == null ? "" : ext.getPendingOperatorPin();
            ext.setOperatorPinSetOnUnit(!newPin.isEmpty());
        }
        ext.clearPendingChanges();
    }

    public synchronized void readModbusMap(cz.maramat.model.UnitConfig cfg) throws IOException {
        byte[] resp = transceive(OP_MODBUS_MAP_GET, new byte[0], 1500);
        if (resp.length < 1) throw new IOException("Invalid MODBUS_MAP_GET response");
        int count = Math.min(64, resp[0] & 0xFF);
        if (resp.length < 1 + count * 8) throw new IOException("Truncated MODBUS_MAP_GET response");
        cfg.getModbusSlaveMap().clear();
        for (int i = 0; i < count; i++) {
            int off = 1 + i * 8;
            var table = cz.maramat.model.UnitConfig.ModbusTable.fromWireCode(resp[off] & 0xFF);
            int kind = resp[off + 1] & 0xFF;
            int mbAddr = (resp[off + 2] & 0xFF) | ((resp[off + 3] & 0xFF) << 8);
            int targetIdx = (resp[off + 4] & 0xFF) | ((resp[off + 5] & 0xFF) << 8);
            boolean readOnly = (resp[off + 6] & 0x01) != 0;
            String targetRef = switch (kind) {
                case 0 -> "DI" + targetIdx;
                case 1 -> "DO" + targetIdx;
                case 2 -> "AI" + targetIdx;
                case 3 -> "AO" + targetIdx;
                case 4 -> "BOOL:" + targetIdx;
                case 5 -> "INT:" + targetIdx;
                case 6 -> "FLOAT:" + targetIdx;
                default -> "DI0";
            };
            cfg.getModbusSlaveMap().add(new cz.maramat.model.UnitConfig.ModbusSlaveEntry(table, mbAddr, targetRef, readOnly));
        }
    }

    public synchronized void writeModbusMap(cz.maramat.model.UnitConfig cfg, cz.maramat.model.Project project) throws IOException {
        java.util.List<cz.maramat.model.UnitConfig.ModbusSlaveEntry> list = cfg.getModbusSlaveMap();
        int count = Math.min(64, list.size());
        java.util.Map<String, Integer> regSlots = null;
        byte[] req = new byte[1 + count * 8];
        req[0] = (byte) count;
        for (int i = 0; i < count; i++) {
            var e = list.get(i);
            int[] resolved = resolveModbusTarget(e.getTargetRef(), project, regSlots);
            if (resolved[2] == 1 && regSlots == null && project != null) {
                regSlots = cz.maramat.compiler.MflwEmitter.emit(project).operandToSlot();
                resolved = resolveModbusTarget(e.getTargetRef(), project, regSlots);
            }
            if (resolved[0] < 0) {
                throw new IOException("Unresolved Modbus target: " + e.getTargetRef());
            }
            int off = 1 + i * 8;
            req[off] = (byte) e.getTable().getWireCode();
            req[off + 1] = (byte) resolved[0];
            req[off + 2] = (byte) (e.getModbusAddr() & 0xFF);
            req[off + 3] = (byte) ((e.getModbusAddr() >>> 8) & 0xFF);
            req[off + 4] = (byte) (resolved[1] & 0xFF);
            req[off + 5] = (byte) ((resolved[1] >>> 8) & 0xFF);
            req[off + 6] = (byte) (e.isReadOnly() ? 1 : 0);
            req[off + 7] = 0;
        }
        transceive(OP_MODBUS_MAP_SET, req, 1500);
    }

    private static final int MQTT_CFG_GET_BYTES = 172;
    private static final int MQTT_CFG_SET_BYTES = 204;
    private static final int MQTT_ENTRY_BYTES = 32;
    private static final int MQTT_PAGE_ENTRIES = 15;

    /** Reads MQTT publisher settings and live status. The broker password is never returned. */
    public synchronized void readMqttConfig(cz.maramat.model.UnitConfig cfg) throws IOException {
        byte[] r = transceive(OP_MQTT_CONFIG_GET, new byte[0], 1500);
        if (r.length < MQTT_CFG_GET_BYTES) throw new IOException("Invalid MQTT_CONFIG_GET response");
        ByteBuffer bb = ByteBuffer.wrap(r).order(ByteOrder.LITTLE_ENDIAN);
        cz.maramat.model.MqttConfig m = cfg.getMqtt();
        m.setEnabled(r[0] != 0);
        cz.maramat.model.MqttConfig.Trigger[] trig = cz.maramat.model.MqttConfig.Trigger.values();
        int t = r[1] & 0xFF;
        m.setTrigger(t < trig.length ? trig[t] : cz.maramat.model.MqttConfig.Trigger.BOTH);
        m.setBrokerPort(bb.getShort(2) & 0xFFFF);
        m.setIntervalMs((int) Math.min(Integer.MAX_VALUE, bb.getInt(4) & 0xFFFFFFFFL));
        m.setKeepAliveSec(bb.getShort(8) & 0xFFFF);
        m.setMinGapMs(bb.getShort(10) & 0xFFFF);
        m.setPasswordStoredOnUnit((r[12] & 0x01) != 0);
        m.setPassword(null);
        m.setLastStatus(new cz.maramat.model.MqttConfig.Status(r[13] & 0xFF, r[14], bb.getInt(16) & 0xFFFFFFFFL));
        m.setBrokerHost(readCString(r, 20, 48));
        m.setClientId(readCString(r, 68, 24));
        m.setUsername(readCString(r, 92, 32));
        m.setBaseTopic(readCString(r, 124, 48));
    }

    public synchronized void writeMqttConfig(cz.maramat.model.UnitConfig cfg) throws IOException {
        cz.maramat.model.MqttConfig m = cfg.getMqtt();
        byte[] req = new byte[MQTT_CFG_SET_BYTES];
        ByteBuffer bb = ByteBuffer.wrap(req).order(ByteOrder.LITTLE_ENDIAN);
        req[0] = (byte) (m.isEnabled() ? 1 : 0);
        req[1] = (byte) m.getTrigger().ordinal();
        bb.putShort(2, (short) m.getBrokerPort());
        bb.putInt(4, m.getIntervalMs());
        bb.putShort(8, (short) m.getKeepAliveSec());
        bb.putShort(10, (short) m.getMinGapMs());
        req[12] = (byte) (m.getPassword() == null ? 0x02 : 0x00);   // 0x02 = keep stored password
        writeCString(m.getBrokerHost(), req, 20, 48);
        writeCString(m.getClientId(), req, 68, 24);
        writeCString(m.getUsername(), req, 92, 32);
        writeCString(m.getBaseTopic(), req, 124, 48);
        if (m.getPassword() != null) {
            writeCString(m.getPassword(), req, 172, 32);
        }
        transceive(OP_MQTT_CONFIG_SET, req, 1500);
        java.util.Arrays.fill(req, (byte) 0);
    }

    public synchronized void readMqttMap(cz.maramat.model.UnitConfig cfg) throws IOException {
        java.util.List<cz.maramat.model.MqttConfig.PublishEntry> out = new java.util.ArrayList<>();
        int total = -1;
        while (total < 0 || out.size() < total) {
            byte[] r = transceive(OP_MQTT_MAP_GET, new byte[]{(byte) out.size()}, 1500);
            if (r.length < 3) throw new IOException("Invalid MQTT_MAP_GET response");
            total = Math.min(cz.maramat.model.MqttConfig.MAX_ENTRIES, r[0] & 0xFF);
            int n = r[2] & 0xFF;
            if ((r[1] & 0xFF) != out.size() || r.length < 3 + n * MQTT_ENTRY_BYTES) {
                throw new IOException("Truncated MQTT_MAP_GET response");
            }
            if (n == 0 && out.size() < total) throw new IOException("Empty MQTT_MAP_GET page");
            ByteBuffer bb = ByteBuffer.wrap(r).order(ByteOrder.LITTLE_ENDIAN);
            for (int i = 0; i < n && out.size() < total; i++) {
                int off = 3 + i * MQTT_ENTRY_BYTES;
                int kind = r[off] & 0xFF;
                int idx = bb.getShort(off + 2) & 0xFFFF;
                out.add(new cz.maramat.model.MqttConfig.PublishEntry(
                        targetRefFromKind(kind, idx),
                        readCString(r, off + 9, 23),
                        (r[off + 1] & 0x01) != 0,
                        bb.getFloat(off + 4),
                        r[off + 8] & 0xFF));
            }
        }
        cfg.getMqtt().getPublishMap().clear();
        cfg.getMqtt().getPublishMap().addAll(out);
    }

    /** Sends the publish map in pages; block-pin targets are resolved to VM slots of the current compile. */
    public synchronized void writeMqttMap(cz.maramat.model.UnitConfig cfg, cz.maramat.model.Project project) throws IOException {
        java.util.List<cz.maramat.model.MqttConfig.PublishEntry> list = cfg.getMqtt().getPublishMap();
        int total = Math.min(cz.maramat.model.MqttConfig.MAX_ENTRIES, list.size());
        java.util.Map<String, Integer> regSlots = null;
        int offset = 0;
        do {
            int n = Math.min(MQTT_PAGE_ENTRIES, total - offset);
            byte[] req = new byte[3 + n * MQTT_ENTRY_BYTES];
            ByteBuffer bb = ByteBuffer.wrap(req).order(ByteOrder.LITTLE_ENDIAN);
            req[0] = (byte) total;
            req[1] = (byte) offset;
            req[2] = (byte) n;
            for (int i = 0; i < n; i++) {
                var e = list.get(offset + i);
                int[] resolved = resolveModbusTarget(e.getTargetRef(), project, regSlots);
                if (resolved[2] == 1 && regSlots == null && project != null) {
                    regSlots = cz.maramat.compiler.MflwEmitter.emit(project).operandToSlot();
                    resolved = resolveModbusTarget(e.getTargetRef(), project, regSlots);
                }
                if (resolved[0] < 0) {
                    throw new IOException("Unresolved MQTT target: " + e.getTargetRef());
                }
                int off = 3 + i * MQTT_ENTRY_BYTES;
                req[off] = (byte) resolved[0];
                req[off + 1] = (byte) (e.isRetain() ? 1 : 0);
                bb.putShort(off + 2, (short) resolved[1]);
                bb.putFloat(off + 4, (float) e.getDeadband());
                req[off + 8] = (byte) e.getDecimals();
                writeCString(e.getTopicName(), req, off + 9, 23);
            }
            transceive(OP_MQTT_MAP_SET, req, 2500);
            offset += n;
        } while (offset < total);
    }

    private static String targetRefFromKind(int kind, int idx) {
        return switch (kind) {
            case 0 -> "DI" + idx;
            case 1 -> "DO" + idx;
            case 2 -> "AI" + idx;
            case 3 -> "AO" + idx;
            case 4 -> "BOOL:" + idx;
            case 5 -> "INT:" + idx;
            case 6 -> "FLOAT:" + idx;
            default -> "DI0";
        };
    }

    private static String readCString(byte[] buf, int off, int fieldBytes) {
        int len = 0;
        while (len < fieldBytes && off + len < buf.length && buf[off + len] != 0) len++;
        return new String(buf, off, len, StandardCharsets.UTF_8);
    }

    private static void writeCString(String s, byte[] buf, int off, int fieldBytes) {
        String t = cz.maramat.model.MqttConfig.truncateUtf8(s == null ? "" : s, fieldBytes - 1);
        byte[] b = t.getBytes(StandardCharsets.UTF_8);
        System.arraycopy(b, 0, buf, off, b.length);
    }

    private static int[] resolveModbusTarget(String ref, cz.maramat.model.Project project, java.util.Map<String, Integer> regSlots) {
        String u = (ref == null ? "DI0" : ref.trim()).toUpperCase();
        if (u.startsWith("DI") && u.length() > 2 && Character.isDigit(u.charAt(2))) {
            return new int[]{0, parseIdx(u.substring(2)), 0};
        }
        if (u.startsWith("DO") && u.length() > 2 && Character.isDigit(u.charAt(2))) {
            return new int[]{1, parseIdx(u.substring(2)), 0};
        }
        if (u.startsWith("AI") && u.length() > 2 && Character.isDigit(u.charAt(2))) {
            return new int[]{2, parseIdx(u.substring(2)), 0};
        }
        if (u.startsWith("AO") && u.length() > 2 && Character.isDigit(u.charAt(2))) {
            return new int[]{3, parseIdx(u.substring(2)), 0};
        }
        if (u.startsWith("BOOL:")) return new int[]{4, parseIdx(u.substring(5)), 0};
        if (u.startsWith("INT:")) return new int[]{5, parseIdx(u.substring(4)), 0};
        if (u.startsWith("FLOAT:")) return new int[]{6, parseIdx(u.substring(6)), 0};

        if (regSlots == null) {
            return new int[]{5, 0, 1};
        }
        Integer slotId = regSlots.get("REG:" + u);
        if (slotId == null) slotId = regSlots.get(ref.trim());
        if (slotId != null) {
            int type = (slotId >>> NativeMaraVm.SLOT_TYPE_SHIFT) & 0x3;
            int idx = slotId & NativeMaraVm.SLOT_INDEX_MASK;
            int kind = switch (type) {
                case NativeMaraVm.TYPE_BOOL -> 4;
                case NativeMaraVm.TYPE_FLOAT -> 6;
                default -> 5;
            };
            return new int[]{kind, idx, 0};
        }
        return new int[]{-1, 0, 0};
    }

    private static int parseIdx(String s) {
        try { return Math.max(0, Integer.parseInt(s.replaceAll("[^0-9]", ""))); }
        catch (Exception e) { return 0; }
    }

    private static String formatIpv4(byte[] buf, int off) {
        return (buf[off] & 0xFF) + "." + (buf[off + 1] & 0xFF) + "." + (buf[off + 2] & 0xFF) + "." + (buf[off + 3] & 0xFF);
    }

    private static void writeIpv4(String ip, byte[] buf, int off) {
        String[] parts = (ip == null ? "" : ip.trim()).split("\\.");
        for (int i = 0; i < 4; i++) {
            int val = 0;
            if (i < parts.length) {
                try { val = Math.clamp(Integer.parseInt(parts[i]), 0, 255); } catch (NumberFormatException ignored) {}
            }
            buf[off + i] = (byte) val;
        }
    }

    private static String decodeDoPin(int val) {
        return (val >= 0 && val <= 27) ? ("DO" + val) : "None";
    }

    private static int encodeDoPin(String pin) {
        if (pin != null && pin.startsWith("DO")) {
            try { return Math.clamp(Integer.parseInt(pin.substring(2)), 0, 27); } catch (NumberFormatException ignored) {}
        }
        return 0xFF;
    }

    public synchronized int writeSlot(int slotId, double value) throws IOException {
        int type = (slotId >>> NativeMaraVm.SLOT_TYPE_SHIFT) & 0x3;
        int valSize = NativeMaraVm.getSlotSize(slotId);
        if (valSize <= 0) return 0;
        ByteBuffer req = ByteBuffer.allocate(4 + valSize).order(ByteOrder.LITTLE_ENDIAN);
        req.putShort((short) 1);
        req.putShort((short) slotId);
        switch (type) {
            case NativeMaraVm.TYPE_BOOL -> req.put((byte) (value != 0.0 ? 1 : 0));
            case NativeMaraVm.TYPE_INT -> req.putInt((int) Math.round(value));
            case NativeMaraVm.TYPE_LONG -> req.putLong(Math.round(value));
            case NativeMaraVm.TYPE_FLOAT -> req.putFloat((float) value);
        }
        byte[] resp = transceive(OP_SLOT_WRITE_BATCH, req.array(), 1000);
        if (resp.length >= 2) {
            return (resp[0] & 0xFF) | ((resp[1] & 0xFF) << 8);
        }
        return 1;
    }

    public static int calcCrc16(byte[] data, int len) {
        int crc = 0xFFFF;
        for (int i = 0; i < len; i++) {
            crc ^= (data[i] & 0xFF) << 8;
            for (int bit = 0; bit < 8; bit++) {
                if ((crc & 0x8000) != 0) crc = ((crc << 1) ^ 0x1021) & 0xFFFF;
                else crc = (crc << 1) & 0xFFFF;
            }
        }
        return crc;
    }

    public static byte[] encodeFrame(int stationId, int seqId, int opcode, byte[] payload) {
        return encodeFrame(stationId, seqId, VERSION_1, opcode, payload);
    }

    public static byte[] encodeFrame(int stationId, int seqId, int verFlags, int opcode, byte[] payload) {
        int pLen = (payload != null) ? payload.length : 0;
        byte[] frame = new byte[HEADER_BYTES + pLen + CRC_BYTES];
        frame[0] = (byte) MAGIC_0;
        frame[1] = (byte) MAGIC_1;
        frame[2] = (byte) (verFlags & 0xFF);
        frame[3] = (byte) (stationId & 0xFF);
        frame[4] = (byte) (seqId & 0xFF);
        frame[5] = (byte) ((seqId >>> 8) & 0xFF);
        frame[6] = (byte) (opcode & 0xFF);
        frame[7] = 0;
        frame[8] = (byte) (pLen & 0xFF);
        frame[9] = (byte) ((pLen >>> 8) & 0xFF);
        if (pLen > 0) {
            System.arraycopy(payload, 0, frame, HEADER_BYTES, pLen);
        }
        int crc = calcCrc16(frame, HEADER_BYTES + pLen);
        frame[HEADER_BYTES + pLen] = (byte) (crc & 0xFF);
        frame[HEADER_BYTES + pLen + 1] = (byte) ((crc >>> 8) & 0xFF);
        return frame;
    }

    private static boolean isV2PlaintextExempt(int opcode) {
        int op = opcode & 0xFF;
        return op == OP_PING || op == OP_GET_INFO || op == OP_AUTH_CHALLENGE || op == OP_AUTH_VERIFY;
    }

    private byte[] transceive(int opcode, byte[] payload, int timeoutMs) throws IOException {
        boolean exempt = isV2PlaintextExempt(opcode);
        boolean useV2 = v2Active && !exempt;
        boolean useLegacyEncrypt = !v2Active && encryptEnabled && !exempt;
        return transceive(opcode, payload, timeoutMs, useLegacyEncrypt, useV2);
    }

    private byte[] transceive(int opcode, byte[] payload, int timeoutMs, boolean useLegacyEncrypt, boolean useV2) throws IOException {
        if (useV2 && v2NextCtr >= 0xFFFFFFFFL) {
            if (lastAuthPassword == null) {
                throw new IOException("MaraProt v2 counter reached 0xFFFFFFFF; re-authentication required");
            }
            authenticate(lastAuthPassword);
            // Re-evaluate framing mode after re-authentication
            useV2 = v2Active && !isV2PlaintextExempt(opcode);
            useLegacyEncrypt = !v2Active && encryptEnabled && !isV2PlaintextExempt(opcode);
        }

        int seqId = nextSeqId++;
        if (nextSeqId > 0xFFFF) nextSeqId = 1;

        long reqCtr = 0L;
        byte[] txFrame;
        if (useV2) {
            if (v2MacKey == null || v2EncKey == null) {
                throw new IOException("MaraProt v2 keys not initialized");
            }
            byte[] plain = (payload == null) ? new byte[0] : payload;
            if (plain.length > V2_MAX_PLAINTEXT_BYTES) {
                throw new IOException("MaraProt v2 plaintext exceeds " + V2_MAX_PLAINTEXT_BYTES + " bytes: " + plain.length);
            }
            reqCtr = v2NextCtr++;
            txFrame = buildV2Frame(stationId, seqId, VERSION_1 | FLAG_MAC, opcode, 0, reqCtr, plain, v2EncKey, v2MacKey, CRYPT_DIR_REQ);
        } else {
            byte[] wirePayload = payload;
            int verFlags = VERSION_1;
            if (useLegacyEncrypt && sessionKey != null) {
                wirePayload = (payload == null) ? new byte[0] : payload.clone();
                if (wirePayload.length > 0) {
                    cryptPayload(sessionKey, seqId, CRYPT_DIR_REQ, wirePayload);
                }
                verFlags |= FLAG_ENCRYPTED;
            }
            txFrame = encodeFrame(stationId, seqId, verFlags, opcode, wirePayload);
        }
        transport.write(txFrame);

        int effectiveTimeoutMs = (transport instanceof MaraTransport.TcpTransport)
                ? Math.max(timeoutMs, 5000)
                : timeoutMs;
        long deadline = System.currentTimeMillis() + effectiveTimeoutMs;
        byte[] hdr = new byte[HEADER_BYTES];
        byte[] tmp = new byte[1];

        while (true) {
            // 1. Sync on SOF 0x4D 0x50
            int state = 0;
            while (state < 2) {
                if (System.currentTimeMillis() > deadline) throw new IOException("Timeout waiting for MaraProt SOF");
                int n = transport.read(tmp, 0, 1, 100);
                if (n == 0) continue;
                int b = tmp[0] & 0xFF;
                if (state == 0 && b == MAGIC_0) {
                    hdr[0] = (byte) b;
                    state = 1;
                } else if (state == 1 && b == MAGIC_1) {
                    hdr[1] = (byte) b;
                    state = 2;
                } else {
                    state = (b == MAGIC_0) ? 1 : 0;
                }
            }

            // 2. Read remaining header + payload + CRC16
            readExact(hdr, 2, HEADER_BYTES - 2, deadline);
            int rxVerFlags = hdr[2] & 0xFF;
            int rxStation = hdr[3] & 0xFF;
            int rxSeq = (hdr[4] & 0xFF) | ((hdr[5] & 0xFF) << 8);
            int rxOp = hdr[6] & 0xFF;
            int rxStatus = hdr[7] & 0xFF;
            int rxLen = (hdr[8] & 0xFF) | ((hdr[9] & 0xFF) << 8);
            if (rxLen > 1024) throw new IOException("Invalid payload length: " + rxLen);

            byte[] fullFrame = new byte[HEADER_BYTES + rxLen + CRC_BYTES];
            System.arraycopy(hdr, 0, fullFrame, 0, HEADER_BYTES);
            readExact(fullFrame, HEADER_BYTES, rxLen + CRC_BYTES, deadline);

            int crcCalc = calcCrc16(fullFrame, HEADER_BYTES + rxLen);
            int crcRx = (fullFrame[HEADER_BYTES + rxLen] & 0xFF) | ((fullFrame[HEADER_BYTES + rxLen + 1] & 0xFF) << 8);
            if (crcCalc != crcRx) throw new IOException("CRC mismatch on MaraProt response");

            // Ignore echoes or stale/mismatched responses and keep reading until our reply arrives
            boolean isResponse = (rxVerFlags & FLAG_RESPONSE) != 0;
            boolean stationOk = (stationId == 0) || (rxStation == (stationId & 0xFF));
            if (!isResponse || rxSeq != seqId || rxOp != (opcode & 0xFF) || !stationOk) {
                continue;
            }

            boolean rxIsMac = (rxVerFlags & FLAG_MAC) != 0;
            boolean rxIsLegacyEnc = (rxVerFlags & FLAG_ENCRYPTED) != 0;
            if (rxIsMac && rxIsLegacyEnc) {
                throw new IOException("Invalid MaraProt response flags (both ENCRYPTED and MAC set)");
            }

            if (useV2) {
                if (rxStatus != 0 && !rxIsMac) {
                    throw buildStatusException(rxStatus, opcode);
                }
                if (!rxIsMac || rxLen < V2_OVERHEAD_BYTES) {
                    throw new IOException("Expected MaraProt v2 authenticated response");
                }
                byte[] ctr4 = Arrays.copyOfRange(fullFrame, HEADER_BYTES, HEADER_BYTES + V2_CTR_BYTES);
                long rxCtr = Integer.toUnsignedLong(ByteBuffer.wrap(ctr4).order(ByteOrder.LITTLE_ENDIAN).getInt());
                if (rxCtr != reqCtr) {
                    throw new IOException("MaraProt v2 counter mismatch: expected " + reqCtr + ", got " + rxCtr);
                }
                int cipherLen = rxLen - V2_OVERHEAD_BYTES;
                byte[] cipher = Arrays.copyOfRange(fullFrame, HEADER_BYTES + V2_CTR_BYTES, HEADER_BYTES + V2_CTR_BYTES + cipherLen);
                byte[] rxTag = Arrays.copyOfRange(fullFrame, HEADER_BYTES + V2_CTR_BYTES + cipherLen, HEADER_BYTES + rxLen);
                byte[] expectedTag = computeTagV2(v2MacKey, CRYPT_DIR_RESP, hdr, ctr4, cipher);
                if (!MessageDigest.isEqual(expectedTag, rxTag)) {
                    throw new IOException("MaraProt v2 MAC verification failed");
                }
                if (cipherLen > 0) {
                    cryptV2(v2EncKey, CRYPT_DIR_RESP, rxCtr, cipher);
                }
                if (rxStatus != 0) {
                    throw buildStatusException(rxStatus, opcode);
                }
                return cipher;
            }

            if (rxIsMac) {
                throw new IOException("Unexpected MaraProt v2 response for non-v2 request");
            }
            if (rxStatus != 0) {
                throw buildStatusException(rxStatus, opcode);
            }

            byte[] respPayload = new byte[rxLen];
            if (rxLen > 0) System.arraycopy(fullFrame, HEADER_BYTES, respPayload, 0, rxLen);
            if (rxIsLegacyEnc && sessionKey != null && rxLen > 0) {
                cryptPayload(sessionKey, rxSeq, CRYPT_DIR_RESP, respPayload);
            }
            return respPayload;
        }
    }

    private static IOException buildStatusException(int rxStatus, int opcode) {
        String errName = switch (rxStatus) {
            case 1 -> "ERR_CRC";
            case 2 -> "ERR_OPCODE";
            case 3 -> "ERR_PARAM";
            case 4 -> "ERR_BUSY";
            case 5 -> "ERR_STATE";
            case 6 -> "ERR_STORAGE (EEPROM write failed)";
            case 7 -> "ERR_AUTH (Authentication failed or required)";
            default -> "ERR_UNKNOWN";
        };
        return new IOException("PLC returned MaraProt " + errName + " (status=" + rxStatus + ", op=0x" + Integer.toHexString(opcode) + ")");
    }

    public static byte[] hmacSha256(byte[] key, byte[]... parts) throws IOException {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            for (byte[] part : parts) {
                if (part != null && part.length > 0) {
                    mac.update(part);
                }
            }
            return mac.doFinal();
        } catch (GeneralSecurityException e) {
            throw new IOException("HmacSHA256 unavailable", e);
        }
    }

    public static byte[] deriveMacKeyV2(byte[] sessionKey) throws IOException {
        return hmacSha256(sessionKey, LABEL_MAC_V2);
    }

    public static byte[] deriveEncKeyV2(byte[] sessionKey) throws IOException {
        return hmacSha256(sessionKey, LABEL_ENC_V2);
    }

    public static void cryptV2(byte[] encKey, int dir, long ctr, byte[] data) throws IOException {
        if (data == null || data.length == 0) return;
        byte[] msg = new byte[7];
        msg[0] = (byte) (dir & 0xFF);
        msg[1] = (byte) (ctr & 0xFF);
        msg[2] = (byte) ((ctr >>> 8) & 0xFF);
        msg[3] = (byte) ((ctr >>> 16) & 0xFF);
        msg[4] = (byte) ((ctr >>> 24) & 0xFF);
        int off = 0;
        int blk = 0;
        while (off < data.length) {
            msg[5] = (byte) (blk & 0xFF);
            msg[6] = (byte) ((blk >>> 8) & 0xFF);
            blk++;
            byte[] ks = hmacSha256(encKey, msg);
            for (int i = 0; i < 32 && off < data.length; i++, off++) {
                data[off] ^= ks[i];
            }
        }
    }

    public static byte[] computeTagV2(byte[] macKey, int dir, byte[] hdr10, byte[] ctr4, byte[] cipher) throws IOException {
        byte[] full = hmacSha256(macKey, new byte[]{(byte) (dir & 0xFF)}, hdr10, ctr4, cipher);
        return Arrays.copyOf(full, V2_TAG_BYTES);
    }

    public static byte[] buildV2Frame(int stationId, int seqId, int verFlags, int opcode, int status,
                                      long ctr, byte[] plaintext, byte[] encKey, byte[] macKey, int dir) throws IOException {
        int plainLen = (plaintext != null) ? plaintext.length : 0;
        int wireLen = V2_OVERHEAD_BYTES + plainLen;
        byte[] cipher = (plainLen > 0) ? plaintext.clone() : new byte[0];
        if (plainLen > 0) {
            cryptV2(encKey, dir, ctr, cipher);
        }
        byte[] ctr4 = new byte[]{
                (byte) (ctr & 0xFF),
                (byte) ((ctr >>> 8) & 0xFF),
                (byte) ((ctr >>> 16) & 0xFF),
                (byte) ((ctr >>> 24) & 0xFF)
        };
        byte[] frame = new byte[HEADER_BYTES + wireLen + CRC_BYTES];
        frame[0] = (byte) MAGIC_0;
        frame[1] = (byte) MAGIC_1;
        frame[2] = (byte) (verFlags & 0xFF);
        frame[3] = (byte) (stationId & 0xFF);
        frame[4] = (byte) (seqId & 0xFF);
        frame[5] = (byte) ((seqId >>> 8) & 0xFF);
        frame[6] = (byte) (opcode & 0xFF);
        frame[7] = (byte) (status & 0xFF);
        frame[8] = (byte) (wireLen & 0xFF);
        frame[9] = (byte) ((wireLen >>> 8) & 0xFF);
        byte[] hdr10 = Arrays.copyOf(frame, HEADER_BYTES);
        byte[] tag = computeTagV2(macKey, dir, hdr10, ctr4, cipher);

        System.arraycopy(ctr4, 0, frame, HEADER_BYTES, V2_CTR_BYTES);
        if (plainLen > 0) {
            System.arraycopy(cipher, 0, frame, HEADER_BYTES + V2_CTR_BYTES, plainLen);
        }
        System.arraycopy(tag, 0, frame, HEADER_BYTES + V2_CTR_BYTES + plainLen, V2_TAG_BYTES);
        int crc = calcCrc16(frame, HEADER_BYTES + wireLen);
        frame[HEADER_BYTES + wireLen] = (byte) (crc & 0xFF);
        frame[HEADER_BYTES + wireLen + 1] = (byte) ((crc >>> 8) & 0xFF);
        return frame;
    }

    public static byte[] sha256Two(byte[] a, byte[] b) throws IOException {
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            if (a != null && a.length > 0) md.update(a);
            if (b != null && b.length > 0) md.update(b);
            return md.digest();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IOException("SHA-256 unavailable", e);
        }
    }

    public static void cryptPayload(byte[] key, int seqId, int dir, byte[] data) throws IOException {
        byte[] iv = new byte[]{(byte) (seqId & 0xFF), (byte) ((seqId >>> 8) & 0xFF), (byte) (dir & 0xFF), 0};
        int offset = 0;
        int blk = 0;
        while (offset < data.length) {
            iv[3] = (byte) (blk++ & 0xFF);
            byte[] stream = sha256Two(key, iv);
            for (int i = 0; i < 32 && offset < data.length; i++, offset++) {
                data[offset] ^= stream[i];
            }
        }
    }

    private void readExact(byte[] buf, int off, int len, long deadline) throws IOException {
        int read = 0;
        while (read < len) {
            long rem = deadline - System.currentTimeMillis();
            if (rem <= 0) throw new IOException("Timeout reading MaraProt frame");
            int n = transport.read(buf, off + read, len - read, (int) Math.min(250, rem));
            read += n;
        }
    }
}
