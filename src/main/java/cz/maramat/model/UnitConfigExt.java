package cz.maramat.model;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

/**
 * Extended PLC unit configuration (MaraProt opcodes 0x59 / 0x5A, 64-byte wire layout):
 * time zone, EU DST rule, DNS server, up to 32-byte admin password, and up to 16-byte Web HMI operator PIN.
 */
public class UnitConfigExt {

    public static final int WIRE_BYTES = 64;
    public static final int LAYOUT_VERSION = 1;
    public static final int MAX_PASSWORD_BYTES = 32;
    public static final int LEGACY_MAX_PASSWORD_BYTES = 10;
    public static final int MAX_PIN_BYTES = 16;
    public static final int MIN_UTC_OFFSET_MIN = -720;
    public static final int MAX_UTC_OFFSET_MIN = 840;
    public static final int DEFAULT_UTC_OFFSET_MIN = 60; // +01:00

    public static final int FLAG_GET_HAS_PW = 0x01;
    public static final int FLAG_GET_HAS_PIN = 0x02;

    public static final int FLAG_SET_PW = 0x01;
    public static final int FLAG_SET_PIN = 0x02;
    public static final int FLAG_SET_TZ = 0x04;
    public static final int FLAG_SET_DNS = 0x08;

    public enum DstRule {
        NONE(0, "None"),
        EU(1, "EU");

        private final int wireCode;
        private final String label;

        DstRule(int wireCode, String label) {
            this.wireCode = wireCode;
            this.label = label;
        }

        public int getWireCode() {
            return wireCode;
        }

        public static DstRule fromWireCode(int code) {
            return (code == 1) ? EU : NONE;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    private DstRule dstRule = DstRule.NONE;
    private int utcOffsetMin = DEFAULT_UTC_OFFSET_MIN;
    private String dnsServer = ""; // empty = automatic (0.0.0.0)
    private boolean adminPasswordSetOnUnit = false;
    private boolean operatorPinSetOnUnit = false;

    private transient int pendingSetFlags = 0;
    private transient String pendingAdminPassword = "";
    private transient String pendingOperatorPin = "";

    public DstRule getDstRule() {
        return dstRule;
    }

    public void setDstRule(DstRule dstRule) {
        this.dstRule = dstRule == null ? DstRule.NONE : dstRule;
    }

    public int getUtcOffsetMin() {
        return utcOffsetMin;
    }

    public void setUtcOffsetMin(int utcOffsetMin) {
        this.utcOffsetMin = Math.clamp(utcOffsetMin, MIN_UTC_OFFSET_MIN, MAX_UTC_OFFSET_MIN);
    }

    /** Empty string means automatic DNS (0.0.0.0 on the wire). */
    public String getDnsServer() {
        return dnsServer;
    }

    public void setDnsServer(String dnsServer) {
        String s = (dnsServer == null) ? "" : dnsServer.trim();
        this.dnsServer = "0.0.0.0".equals(s) ? "" : s;
    }

    public boolean isAdminPasswordSetOnUnit() {
        return adminPasswordSetOnUnit;
    }

    public void setAdminPasswordSetOnUnit(boolean adminPasswordSetOnUnit) {
        this.adminPasswordSetOnUnit = adminPasswordSetOnUnit;
    }

    public boolean isOperatorPinSetOnUnit() {
        return operatorPinSetOnUnit;
    }

    public void setOperatorPinSetOnUnit(boolean operatorPinSetOnUnit) {
        this.operatorPinSetOnUnit = operatorPinSetOnUnit;
    }

    public int getPendingSetFlags() {
        return pendingSetFlags;
    }

    public void clearPendingChanges() {
        pendingSetFlags = 0;
        pendingAdminPassword = "";
        pendingOperatorPin = "";
    }

    public void requestTimeZoneChange(int utcOffsetMin, DstRule dstRule) {
        setUtcOffsetMin(utcOffsetMin);
        setDstRule(dstRule);
        pendingSetFlags |= FLAG_SET_TZ;
    }

    public void requestDnsChange(String dnsServer) {
        setDnsServer(dnsServer);
        pendingSetFlags |= FLAG_SET_DNS;
    }

    public void requestAdminPasswordChange(String newPassword) {
        pendingAdminPassword = (newPassword == null) ? "" : MqttConfig.truncateUtf8(newPassword, MAX_PASSWORD_BYTES);
        pendingSetFlags |= FLAG_SET_PW;
    }

    public void requestOperatorPinChange(String newPin) {
        pendingOperatorPin = (newPin == null) ? "" : MqttConfig.truncateUtf8(newPin, MAX_PIN_BYTES);
        pendingSetFlags |= FLAG_SET_PIN;
    }

    public String getPendingAdminPassword() {
        return pendingAdminPassword;
    }

    public String getPendingOperatorPin() {
        return pendingOperatorPin;
    }

    /** Populates fields from a 64-byte PROT_OP_UNIT_CONFIG_EXT_GET (0x59) response. */
    public void decodeGetResponse(byte[] resp) {
        if (resp == null || resp.length < WIRE_BYTES) {
            throw new IllegalArgumentException("Expected at least " + WIRE_BYTES + " bytes for UNIT_CONFIG_EXT_GET");
        }
        int ver = resp[0] & 0xFF;
        if (ver != LAYOUT_VERSION) {
            throw new IllegalArgumentException("Unsupported UNIT_CONFIG_EXT layout version: " + ver);
        }
        ByteBuffer bb = ByteBuffer.wrap(resp).order(ByteOrder.LITTLE_ENDIAN);
        this.dstRule = DstRule.fromWireCode(resp[1] & 0xFF);
        int rawOffset = bb.getShort(2);
        this.utcOffsetMin = Math.clamp(rawOffset, MIN_UTC_OFFSET_MIN, MAX_UTC_OFFSET_MIN);
        String dns = (resp[4] & 0xFF) + "." + (resp[5] & 0xFF) + "." + (resp[6] & 0xFF) + "." + (resp[7] & 0xFF);
        this.dnsServer = "0.0.0.0".equals(dns) ? "" : dns;
        int flags = resp[8] & 0xFF;
        this.adminPasswordSetOnUnit = (flags & FLAG_GET_HAS_PW) != 0;
        this.operatorPinSetOnUnit = (flags & FLAG_GET_HAS_PIN) != 0;
        clearPendingChanges();
    }

    /** Encodes a 64-byte PROT_OP_UNIT_CONFIG_EXT_SET (0x5A) request using {@code pendingSetFlags}. */
    public byte[] encodeSetRequest() {
        byte[] req = new byte[WIRE_BYTES];
        ByteBuffer bb = ByteBuffer.wrap(req).order(ByteOrder.LITTLE_ENDIAN);
        req[0] = (byte) LAYOUT_VERSION;
        req[1] = (byte) dstRule.getWireCode();
        bb.putShort(2, (short) Math.clamp(utcOffsetMin, MIN_UTC_OFFSET_MIN, MAX_UTC_OFFSET_MIN));
        byte[] dnsBytes = dnsServer.isBlank() ? new byte[4] : parseIpv4Bytes(dnsServer);
        if (dnsBytes == null) {
            throw new IllegalArgumentException("Invalid DNS server IPv4 address: " + dnsServer);
        }
        System.arraycopy(dnsBytes, 0, req, 4, 4);
        req[8] = (byte) (pendingSetFlags & 0xFF);
        if ((pendingSetFlags & FLAG_SET_PW) != 0 && pendingAdminPassword != null && !pendingAdminPassword.isEmpty()) {
            byte[] pwBytes = MqttConfig.truncateUtf8(pendingAdminPassword, MAX_PASSWORD_BYTES).getBytes(StandardCharsets.UTF_8);
            System.arraycopy(pwBytes, 0, req, 10, pwBytes.length);
        }
        if ((pendingSetFlags & FLAG_SET_PIN) != 0 && pendingOperatorPin != null && !pendingOperatorPin.isEmpty()) {
            byte[] pinBytes = MqttConfig.truncateUtf8(pendingOperatorPin, MAX_PIN_BYTES).getBytes(StandardCharsets.UTF_8);
            System.arraycopy(pinBytes, 0, req, 42, pinBytes.length);
        }
        return req;
    }

    public static String formatUtcOffset(int offsetMinutes) {
        int clamped = Math.clamp(offsetMinutes, MIN_UTC_OFFSET_MIN, MAX_UTC_OFFSET_MIN);
        char sign = clamped < 0 ? '-' : '+';
        int abs = Math.abs(clamped);
        return String.format("UTC%c%02d:%02d", sign, abs / 60, abs % 60);
    }

    /** Parses a dotted-quad IPv4 address into 4 unsigned bytes, or returns null if invalid. */
    public static byte[] parseIpv4Bytes(String text) {
        if (text == null) return null;
        String trimmed = text.trim();
        if (trimmed.isEmpty()) return null;
        String[] parts = trimmed.split("\\.", -1);
        if (parts.length != 4) return null;
        byte[] out = new byte[4];
        for (int i = 0; i < 4; i++) {
            String p = parts[i];
            if (p.isEmpty() || p.length() > 3) return null;
            for (int c = 0; c < p.length(); c++) {
                if (!Character.isDigit(p.charAt(c))) return null;
            }
            if (p.length() > 1 && p.charAt(0) == '0') return null;
            int v = Integer.parseInt(p);
            if (v < 0 || v > 255) return null;
            out[i] = (byte) v;
        }
        return out;
    }

    public static int ipv4BytesToInt(byte[] b) {
        Objects.requireNonNull(b);
        return ((b[0] & 0xFF) << 24) | ((b[1] & 0xFF) << 16) | ((b[2] & 0xFF) << 8) | (b[3] & 0xFF);
    }

    public static boolean isValidIpv4(String text) {
        return parseIpv4Bytes(text) != null;
    }

    /** Validates a contiguous IPv4 subnet mask (e.g. 255.255.255.0), rejecting 0.0.0.0 and 255.255.255.255. */
    public static boolean isValidSubnetMask(String text) {
        byte[] b = parseIpv4Bytes(text);
        if (b == null) return false;
        int m = ipv4BytesToInt(b);
        if (m == 0 || m == -1) return false;
        long inv = (~m) & 0xFFFFFFFFL;
        return (inv & (inv + 1L)) == 0L;
    }

    /**
     * Validates static IP, subnet mask, and gateway together.
     * Returns null if valid, or a user-facing validation error message.
     */
    public static String validateStaticNetwork(String staticIpText, String maskText, String gatewayText) {
        byte[] ipBytes = parseIpv4Bytes(staticIpText);
        if (ipBytes == null) {
            return "Static IPv4 must be a valid dotted-quad address (e.g. 192.168.1.77).";
        }
        int ip = ipv4BytesToInt(ipBytes);
        int firstOctet = ipBytes[0] & 0xFF;
        if (ip == 0 || ip == -1 || firstOctet == 0 || firstOctet == 127 || firstOctet >= 224) {
            return "Static IPv4 cannot be 0.0.0.0, 255.255.255.255, loopback (127.x), or multicast/reserved.";
        }

        if (!isValidSubnetMask(maskText)) {
            return "Subnet Mask must be a valid contiguous mask (e.g. 255.255.255.0).";
        }
        int mask = ipv4BytesToInt(parseIpv4Bytes(maskText));
        int hostPart = ip & ~mask;
        int broadcastHost = ~mask;
        if (broadcastHost != 1 && (hostPart == 0 || hostPart == broadcastHost)) {
            return "Static IPv4 cannot be the network or broadcast address for the configured Subnet Mask.";
        }

        byte[] gwBytes = parseIpv4Bytes(gatewayText);
        if (gwBytes == null) {
            return "Gateway must be a valid IPv4 address (use 0.0.0.0 if no gateway is used).";
        }
        int gw = ipv4BytesToInt(gwBytes);
        if (gw != 0) {
            if (gw == -1 || (gwBytes[0] & 0xFF) == 127 || (gwBytes[0] & 0xFF) >= 224) {
                return "Gateway cannot be 255.255.255.255, loopback, or multicast/reserved.";
            }
            if ((gw & mask) != (ip & mask)) {
                return "Gateway must be in the same subnet as Static IPv4.";
            }
            if (gw == ip) {
                return "Gateway cannot be the same as Static IPv4.";
            }
        }
        return null;
    }

    /**
     * Validates DNS server input (empty or 0.0.0.0 means automatic).
     * Returns null if valid, or a user-facing validation error message.
     */
    public static String validateDnsServer(String dnsText) {
        if (dnsText == null || dnsText.isBlank()) {
            return null;
        }
        byte[] b = parseIpv4Bytes(dnsText);
        if (b == null) {
            return "DNS Server must be empty (automatic) or a valid IPv4 address (e.g. 1.1.1.1).";
        }
        int v = ipv4BytesToInt(b);
        if (v == -1 || (b[0] & 0xFF) >= 224) {
            return "DNS Server cannot be 255.255.255.255 or a multicast/reserved address.";
        }
        return null;
    }
}
