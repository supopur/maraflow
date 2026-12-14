package cz.maramat.comm;

import cz.maramat.model.UnitConfigExt;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MaraProtClientV2Test {

    private static final HexFormat HEX = HexFormat.of();

    @Test
    void vector1KeyDerivationAndLoginProof() throws Exception {
        byte[] pw = "testpass".getBytes(StandardCharsets.UTF_8);
        byte[] challenge = HEX.parseHex("000102030405060708090a0b0c0d0e0f");

        byte[] sessionKey = MaraProtClient.sha256Two(pw, challenge);
        byte[] proof = MaraProtClient.sha256Two(sessionKey, challenge);
        byte[] macKey = MaraProtClient.deriveMacKeyV2(sessionKey);
        byte[] encKey = MaraProtClient.deriveEncKeyV2(sessionKey);

        assertEquals("1f56a75c91009b16111eb91ca00be4768798d7855155883e634915a585723441", HEX.formatHex(sessionKey));
        assertEquals("aef5e987bf1c74a9bb85609287278c163003436781bee937a282828efeb84371", HEX.formatHex(proof));
        assertEquals("fdaafe9d0c422c17cfbf763df6de6c267a0ff3a747f962688ff1959228306445", HEX.formatHex(macKey));
        assertEquals("8e3497237738d9ada3bd859fe7fa19f1f279eaa49b443f35fa388359ce49c4eb", HEX.formatHex(encKey));
    }

    @Test
    void vector2SingleBlockRequestAndResponse() throws Exception {
        byte[] macKey = HEX.parseHex("fdaafe9d0c422c17cfbf763df6de6c267a0ff3a747f962688ff1959228306445");
        byte[] encKey = HEX.parseHex("8e3497237738d9ada3bd859fe7fa19f1f279eaa49b443f35fa388359ce49c4eb");

        byte[] reqFrame = MaraProtClient.buildV2Frame(
                0x01, 0x002A,
                MaraProtClient.VERSION_1 | MaraProtClient.FLAG_MAC,
                MaraProtClient.OP_VM_CONTROL, 0,
                1L, new byte[]{0x01}, encKey, macKey, MaraProtClient.CRYPT_DIR_REQ
        );
        assertEquals("4d5018012a0011001500010000004be0bf50bc4a8ef1aa9770c60f27c57bee09c2", HEX.formatHex(reqFrame));

        byte[] respFrame = MaraProtClient.buildV2Frame(
                0x01, 0x002A,
                MaraProtClient.VERSION_1 | MaraProtClient.FLAG_RESPONSE | MaraProtClient.FLAG_MAC,
                MaraProtClient.OP_VM_CONTROL, 0,
                1L, new byte[]{0x01, 0x00}, encKey, macKey, MaraProtClient.CRYPT_DIR_RESP
        );
        assertEquals("4d5019012a0011001600010000006d0533cacc9fdbf46b7fa1ec2c2dff9271bb175d", HEX.formatHex(respFrame));
    }

    @Test
    void vector3MultiBlockRequestAndResponse() throws Exception {
        byte[] macKey = HEX.parseHex("fdaafe9d0c422c17cfbf763df6de6c267a0ff3a747f962688ff1959228306445");
        byte[] encKey = HEX.parseHex("8e3497237738d9ada3bd859fe7fa19f1f279eaa49b443f35fa388359ce49c4eb");

        byte[] reqPlain = HEX.parseHex("0600000044332211010045332211020046332211030047332211040048332211050049332211");
        byte[] reqFrame = MaraProtClient.buildV2Frame(
                0x01, 0x002B,
                MaraProtClient.VERSION_1 | MaraProtClient.FLAG_MAC,
                MaraProtClient.OP_SLOT_WRITE_BATCH, 0,
                2L, reqPlain, encKey, macKey, MaraProtClient.CRYPT_DIR_REQ
        );
        assertEquals(
                "4d5018012b0033003a00020000001735930e2c5b17a9455788b18333820edddadd74bd2ff6ebc6ba29708a6834068ae2104403fb8c381cce94c6ab11f310fb09f9ec4b850500",
                HEX.formatHex(reqFrame)
        );

        byte[] respFrame = MaraProtClient.buildV2Frame(
                0x01, 0x002B,
                MaraProtClient.VERSION_1 | MaraProtClient.FLAG_RESPONSE | MaraProtClient.FLAG_MAC,
                MaraProtClient.OP_SLOT_WRITE_BATCH, 0,
                2L, new byte[]{0x06, 0x00}, encKey, macKey, MaraProtClient.CRYPT_DIR_RESP
        );
        assertEquals("4d5019012b0033001600020000003cefded6ac2255325978ce936e1017c509a001f2", HEX.formatHex(respFrame));
    }

    @Test
    void roundTripAgainstFakeV2ServerAndBatchLimits() throws Exception {
        FakePlcTransport fake = new FakePlcTransport(true, 512, "testpass");
        try (MaraProtClient client = new MaraProtClient(fake, 1)) {
            client.connect();
            MaraProtClient.PlcInfo info = client.getInfo();
            assertTrue(info.supportsMacFraming());
            assertTrue(info.supportsUnitConfigExt());

            client.authenticate("testpass");
            assertTrue(client.isV2Active());
            assertEquals(1L, client.getV2NextCtr());
            assertEquals(492, client.maxPlaintextBytes());

            // PING remains plaintext even in v2 mode and does not advance counter
            long uptime = client.ping(12345);
            assertEquals(999L, uptime);
            assertFalse(fake.lastRequestWasV2);
            assertEquals(1L, client.getV2NextCtr());

            // Protected command uses v2 with strictly increasing counter
            MaraProtClient.VmStatus st = client.getVmStatus();
            assertTrue(fake.lastRequestWasV2);
            assertEquals(1L, fake.lastRxCtr);
            assertEquals(1, st.runState());
            assertEquals(2L, client.getV2NextCtr());

            // Extended unit config GET / SET round trip
            UnitConfigExt ext = new UnitConfigExt();
            client.readUnitConfigExt(ext);
            assertEquals(60, ext.getUtcOffsetMin());
            assertEquals(UnitConfigExt.DstRule.NONE, ext.getDstRule());
            assertEquals("1.1.1.1", ext.getDnsServer());
            assertTrue(ext.isAdminPasswordSetOnUnit());
            assertFalse(ext.isOperatorPinSetOnUnit());

            ext.requestTimeZoneChange(-300, UnitConfigExt.DstRule.EU);
            ext.requestDnsChange("");
            ext.requestAdminPasswordChange("very-long-admin-password-32bytes");
            ext.requestOperatorPinChange("987654");
            client.writeUnitConfigExt(ext);
            assertEquals(3L, fake.lastRxCtr);

            UnitConfigExt ext2 = new UnitConfigExt();
            client.readUnitConfigExt(ext2);
            assertEquals(-300, ext2.getUtcOffsetMin());
            assertEquals(UnitConfigExt.DstRule.EU, ext2.getDstRule());
            assertEquals("", ext2.getDnsServer());
            assertTrue(ext2.isOperatorPinSetOnUnit());

            // Watch subscribe with 256 slots must chunk <= 492 plaintext bytes (244 slots max at 512 MTU)
            int[] slots = new int[256];
            for (int i = 0; i < slots.length; i++) {
                slots[i] = i; // BOOL slots
            }
            fake.maxObservedPlaintext = 0;
            client.watchSubscribe(slots);
            assertTrue(fake.maxObservedPlaintext <= 500);
            assertTrue(fake.maxObservedPlaintext <= 492);

            // Slot read batch with 256 slots must also chunk <= 492 plaintext bytes
            fake.maxObservedPlaintext = 0;
            Map<Integer, byte[]> read = client.readSlotBatch(slots);
            assertEquals(256, read.size());
            assertTrue(fake.maxObservedPlaintext <= 492);
        }
    }

    @Test
    void badTagThrowsIOException() throws Exception {
        FakePlcTransport fake = new FakePlcTransport(true, 512, "testpass");
        try (MaraProtClient client = new MaraProtClient(fake, 1)) {
            client.connect();
            client.authenticate("testpass");
            fake.corruptNextResponseTag = true;
            IOException ex = assertThrows(IOException.class, client::getVmStatus);
            assertTrue(ex.getMessage().contains("MAC"));
        }
    }

    @Test
    void badResponseCounterThrowsIOException() throws Exception {
        FakePlcTransport fake = new FakePlcTransport(true, 512, "testpass");
        try (MaraProtClient client = new MaraProtClient(fake, 1)) {
            client.connect();
            client.authenticate("testpass");
            fake.tamperNextResponseCtr = true;
            IOException ex = assertThrows(IOException.class, client::getVmStatus);
            assertTrue(ex.getMessage().contains("counter"));
        }
    }

    @Test
    void counterExhaustionAt0xFFFFFFFFTriggersRelogin() throws Exception {
        FakePlcTransport fake = new FakePlcTransport(true, 512, "testpass");
        try (MaraProtClient client = new MaraProtClient(fake, 1)) {
            client.connect();
            client.authenticate("testpass");
            assertEquals(1, fake.authVerifyCount);

            // Advance near exhaustion
            fake.serverLastCtr = 0xFFFFFFFDL;
            client.setV2NextCtrForTest(0xFFFFFFFEL);
            client.getVmStatus();
            assertEquals(0xFFFFFFFEL, fake.lastRxCtr);
            assertEquals(0xFFFFFFFFL, client.getV2NextCtr());

            // Next call would reach 0xFFFFFFFF -> client must re-login automatically and reset counter to 1
            client.getVmStatus();
            assertEquals(2, fake.authVerifyCount);
            assertEquals(1L, fake.lastRxCtr);
            assertEquals(2L, client.getV2NextCtr());

            // Change password via writeUnitConfigExt, then exhaust counter again -> re-login uses new password
            UnitConfigExt pwExt = new UnitConfigExt();
            pwExt.requestAdminPasswordChange("new-password-over-10-bytes!");
            client.writeUnitConfigExt(pwExt);
            fake.serverLastCtr = 0xFFFFFFFDL;
            client.setV2NextCtrForTest(0xFFFFFFFEL);
            client.getVmStatus();
            client.getVmStatus();
            assertEquals(3, fake.authVerifyCount);
            assertEquals(2L, client.getV2NextCtr());
        }
    }

    @Test
    void legacyFirmware111UsesLegacyFramingUnchanged() throws Exception {
        FakePlcTransport fake = new FakePlcTransport(false, 520, "admin");
        try (MaraProtClient client = new MaraProtClient(fake, 1)) {
            client.connect();
            MaraProtClient.PlcInfo info = client.getInfo();
            assertFalse(info.supportsMacFraming());
            assertFalse(info.supportsUnitConfigExt());

            client.authenticate("admin");
            assertFalse(client.isV2Active());
            assertEquals(32, fake.lastAuthVerifyLen);

            MaraProtClient.VmStatus st = client.getVmStatus();
            assertFalse(fake.lastRequestWasV2);
            assertTrue(fake.lastRequestWasLegacyEnc);
            assertEquals(1, st.runState());
        }
    }

    /** In-memory MaraProt server simulating both v2-capable and legacy 1.1.1 firmware. */
    private static final class FakePlcTransport implements MaraTransport {
        private final boolean v2Capable;
        private final int maxMtu;
        private String password;
        private String operatorPin = "";
        private int utcOffsetMin = 60;
        private int dstRule = 0;
        private byte[] dnsServer = new byte[]{1, 1, 1, 1};

        private boolean open;
        private final ByteArrayOutputStream rxBuffer = new ByteArrayOutputStream();
        private final ByteArrayOutputStream txToClient = new ByteArrayOutputStream();
        private byte[] readBuf = new byte[0];
        private int readPos = 0;

        private byte[] challenge = HEX.parseHex("000102030405060708090a0b0c0d0e0f");
        private byte[] sessionKey;
        private byte[] macKey;
        private byte[] encKey;
        private boolean v2SessionActive;
        private long serverLastCtr = 0L;

        int authVerifyCount = 0;
        int lastAuthVerifyLen = 0;
        boolean lastRequestWasV2 = false;
        boolean lastRequestWasLegacyEnc = false;
        long lastRxCtr = 0L;
        int maxObservedPlaintext = 0;
        boolean corruptNextResponseTag = false;
        boolean tamperNextResponseCtr = false;

        FakePlcTransport(boolean v2Capable, int maxMtu, String password) {
            this.v2Capable = v2Capable;
            this.maxMtu = maxMtu;
            this.password = password;
        }

        @Override
        public void open() {
            open = true;
            rxBuffer.reset();
            txToClient.reset();
            readBuf = new byte[0];
            readPos = 0;
        }

        @Override
        public boolean isOpen() {
            return open;
        }

        @Override
        public void close() {
            open = false;
        }

        @Override
        public void write(byte[] data) throws IOException {
            rxBuffer.write(data);
            byte[] frame = rxBuffer.toByteArray();
            if (frame.length < MaraProtClient.HEADER_BYTES) return;
            int pLen = (frame[8] & 0xFF) | ((frame[9] & 0xFF) << 8);
            int total = MaraProtClient.HEADER_BYTES + pLen + MaraProtClient.CRC_BYTES;
            if (frame.length < total) return;
            rxBuffer.reset();
            handleFrame(Arrays.copyOf(frame, total));
        }

        @Override
        public int read(byte[] buf, int offset, int len, int timeoutMs) {
            if (readPos >= readBuf.length) {
                if (txToClient.size() == 0) return 0;
                readBuf = txToClient.toByteArray();
                txToClient.reset();
                readPos = 0;
            }
            int avail = Math.min(len, readBuf.length - readPos);
            System.arraycopy(readBuf, readPos, buf, offset, avail);
            readPos += avail;
            return avail;
        }

        private void handleFrame(byte[] frame) throws IOException {
            int verFlags = frame[2] & 0xFF;
            int station = frame[3] & 0xFF;
            int seqId = (frame[4] & 0xFF) | ((frame[5] & 0xFF) << 8);
            int opcode = frame[6] & 0xFF;
            int pLen = (frame[8] & 0xFF) | ((frame[9] & 0xFF) << 8);

            boolean isV2 = (verFlags & MaraProtClient.FLAG_MAC) != 0;
            boolean isLegEnc = (verFlags & MaraProtClient.FLAG_ENCRYPTED) != 0;
            lastRequestWasV2 = isV2;
            lastRequestWasLegacyEnc = isLegEnc;

            byte[] plain;
            long reqCtr = 0;
            if (isV2) {
                byte[] hdr10 = Arrays.copyOf(frame, 10);
                byte[] ctr4 = Arrays.copyOfRange(frame, 10, 14);
                reqCtr = Integer.toUnsignedLong(ByteBuffer.wrap(ctr4).order(ByteOrder.LITTLE_ENDIAN).getInt());
                int cLen = pLen - 20;
                byte[] cipher = Arrays.copyOfRange(frame, 14, 14 + cLen);
                byte[] rxTag = Arrays.copyOfRange(frame, 14 + cLen, 14 + cLen + 16);
                byte[] calcTag = MaraProtClient.computeTagV2(macKey, MaraProtClient.CRYPT_DIR_REQ, hdr10, ctr4, cipher);
                if (!MessageDigest.isEqual(calcTag, rxTag) || reqCtr <= serverLastCtr) {
                    sendPlainResponse(station, seqId, opcode, 7, new byte[0]);
                    return;
                }
                serverLastCtr = reqCtr;
                lastRxCtr = reqCtr;
                plain = cipher.clone();
                MaraProtClient.cryptV2(encKey, MaraProtClient.CRYPT_DIR_REQ, reqCtr, plain);
            } else if (isLegEnc) {
                plain = Arrays.copyOfRange(frame, 10, 10 + pLen);
                MaraProtClient.cryptPayload(sessionKey, seqId, MaraProtClient.CRYPT_DIR_REQ, plain);
            } else {
                plain = Arrays.copyOfRange(frame, 10, 10 + pLen);
            }
            if (plain.length > maxObservedPlaintext) {
                maxObservedPlaintext = plain.length;
            }

            byte[] resp;
            int status = 0;
            switch (opcode) {
                case MaraProtClient.OP_PING -> {
                    int echo = plain.length >= 4 ? ByteBuffer.wrap(plain).order(ByteOrder.LITTLE_ENDIAN).getInt(0) : 0;
                    resp = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putInt(echo).putInt(999).array();
                }
                case MaraProtClient.OP_GET_INFO -> {
                    ByteBuffer bb = ByteBuffer.allocate(v2Capable ? 48 : 44).order(ByteOrder.LITTLE_ENDIAN);
                    bb.putShort((short) 0x0001).putShort((short) 0x0407).putInt(v2Capable ? 0x00010200 : 0x00010101);
                    bb.put((byte) 1).putShort((short) maxMtu).put((byte) 1).putInt(0).putInt(0);
                    byte[] name = new byte[24];
                    System.arraycopy("Duino - S".getBytes(StandardCharsets.US_ASCII), 0, name, 0, 9);
                    bb.put(name);
                    if (v2Capable) {
                        bb.putInt(MaraProtClient.CAP_MAC_FRAMING | MaraProtClient.CAP_UNIT_CFG_EXT | MaraProtClient.CAP_HTTP_ADMIN);
                    }
                    resp = bb.array();
                }
                case MaraProtClient.OP_AUTH_CHALLENGE -> {
                    resp = new byte[17];
                    resp[0] = (byte) (password.isEmpty() ? 0 : 1);
                    System.arraycopy(challenge, 0, resp, 1, 16);
                }
                case MaraProtClient.OP_AUTH_VERIFY -> {
                    authVerifyCount++;
                    lastAuthVerifyLen = plain.length;
                    byte[] key = MaraProtClient.sha256Two(password.getBytes(StandardCharsets.UTF_8), challenge);
                    byte[] expected = MaraProtClient.sha256Two(key, challenge);
                    if (!MessageDigest.isEqual(expected, Arrays.copyOf(plain, 32))) {
                        sendPlainResponse(station, seqId, opcode, 7, new byte[0]);
                        return;
                    }
                    sessionKey = key;
                    serverLastCtr = 0L;
                    if (v2Capable && plain.length >= 33 && plain[32] == 1) {
                        macKey = MaraProtClient.deriveMacKeyV2(key);
                        encKey = MaraProtClient.deriveEncKeyV2(key);
                        v2SessionActive = true;
                        resp = new byte[]{1, 1};
                    } else {
                        v2SessionActive = false;
                        resp = new byte[]{1};
                    }
                    sendPlainResponse(station, seqId, opcode, 0, resp);
                    return;
                }
                case MaraProtClient.OP_VM_STATUS -> {
                    ByteBuffer bb = ByteBuffer.allocate(32).order(ByteOrder.LITTLE_ENDIAN);
                    bb.put((byte) 1); // running
                    resp = bb.array();
                }
                case MaraProtClient.OP_WATCH_SUBSCRIBE -> {
                    resp = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN)
                            .putShort((short) 256).putShort((short) 1).array();
                }
                case MaraProtClient.OP_SLOT_READ_BATCH -> {
                    int count = ByteBuffer.wrap(plain).order(ByteOrder.LITTLE_ENDIAN).getShort(0) & 0xFFFF;
                    int maxPlain = v2SessionActive ? (maxMtu - 20) : maxMtu;
                    ByteBuffer bb = ByteBuffer.allocate(maxPlain).order(ByteOrder.LITTLE_ENDIAN);
                    int pos = 2;
                    int emitted = 0;
                    for (int i = 0; i < count && (pos + 3) <= maxPlain; i++) {
                        int slotId = ByteBuffer.wrap(plain).order(ByteOrder.LITTLE_ENDIAN).getShort(2 + i * 2) & 0xFFFF;
                        bb.putShort(pos, (short) slotId);
                        bb.put(pos + 2, (byte) (i & 1));
                        pos += 3;
                        emitted++;
                    }
                    bb.putShort(0, (short) emitted);
                    resp = Arrays.copyOf(bb.array(), pos);
                }
                case MaraProtClient.OP_UNIT_CONFIG_EXT_GET -> {
                    ByteBuffer bb = ByteBuffer.allocate(64).order(ByteOrder.LITTLE_ENDIAN);
                    bb.put(0, (byte) 1);
                    bb.put(1, (byte) dstRule);
                    bb.putShort(2, (short) utcOffsetMin);
                    System.arraycopy(dnsServer, 0, bb.array(), 4, 4);
                    int f = (!password.isEmpty() ? 1 : 0) | (!operatorPin.isEmpty() ? 2 : 0);
                    bb.put(8, (byte) f);
                    resp = bb.array();
                }
                case MaraProtClient.OP_UNIT_CONFIG_EXT_SET -> {
                    int f = plain[8] & 0xFF;
                    if ((f & UnitConfigExt.FLAG_SET_TZ) != 0) {
                        dstRule = plain[1] & 0xFF;
                        utcOffsetMin = ByteBuffer.wrap(plain).order(ByteOrder.LITTLE_ENDIAN).getShort(2);
                    }
                    if ((f & UnitConfigExt.FLAG_SET_DNS) != 0) {
                        System.arraycopy(plain, 4, dnsServer, 0, 4);
                    }
                    if ((f & UnitConfigExt.FLAG_SET_PW) != 0) {
                        int len = 0;
                        while (len < 32 && plain[10 + len] != 0) len++;
                        password = new String(plain, 10, len, StandardCharsets.UTF_8);
                    }
                    if ((f & UnitConfigExt.FLAG_SET_PIN) != 0) {
                        int len = 0;
                        while (len < 16 && plain[42 + len] != 0) len++;
                        operatorPin = new String(plain, 42, len, StandardCharsets.UTF_8);
                    }
                    resp = new byte[]{1};
                }
                default -> {
                    status = 2;
                    resp = new byte[0];
                }
            }

            if (isV2) {
                long respCtr = tamperNextResponseCtr ? (reqCtr + 1) : reqCtr;
                tamperNextResponseCtr = false;
                byte[] out = MaraProtClient.buildV2Frame(
                        station, seqId,
                        MaraProtClient.VERSION_1 | MaraProtClient.FLAG_RESPONSE | MaraProtClient.FLAG_MAC | (status != 0 ? MaraProtClient.FLAG_ERROR : 0),
                        opcode, status, respCtr, resp, encKey, macKey, MaraProtClient.CRYPT_DIR_RESP
                );
                if (corruptNextResponseTag) {
                    corruptNextResponseTag = false;
                    out[out.length - 3] ^= (byte) 0xFF;
                    int crc = MaraProtClient.calcCrc16(out, out.length - 2);
                    out[out.length - 2] = (byte) (crc & 0xFF);
                    out[out.length - 1] = (byte) ((crc >>> 8) & 0xFF);
                }
                txToClient.write(out);
            } else if (isLegEnc) {
                byte[] encResp = resp.clone();
                if (encResp.length > 0) {
                    MaraProtClient.cryptPayload(sessionKey, seqId, MaraProtClient.CRYPT_DIR_RESP, encResp);
                }
                sendFrame(station, seqId, MaraProtClient.VERSION_1 | MaraProtClient.FLAG_RESPONSE | MaraProtClient.FLAG_ENCRYPTED, opcode, status, encResp);
            } else {
                sendPlainResponse(station, seqId, opcode, status, resp);
            }
        }

        private void sendPlainResponse(int station, int seqId, int opcode, int status, byte[] payload) throws IOException {
            int vf = MaraProtClient.VERSION_1 | MaraProtClient.FLAG_RESPONSE | (status != 0 ? MaraProtClient.FLAG_ERROR : 0);
            sendFrame(station, seqId, vf, opcode, status, payload);
        }

        private void sendFrame(int station, int seqId, int verFlags, int opcode, int status, byte[] payload) throws IOException {
            int pLen = payload.length;
            byte[] f = new byte[10 + pLen + 2];
            f[0] = (byte) MaraProtClient.MAGIC_0;
            f[1] = (byte) MaraProtClient.MAGIC_1;
            f[2] = (byte) verFlags;
            f[3] = (byte) station;
            f[4] = (byte) (seqId & 0xFF);
            f[5] = (byte) ((seqId >>> 8) & 0xFF);
            f[6] = (byte) opcode;
            f[7] = (byte) status;
            f[8] = (byte) (pLen & 0xFF);
            f[9] = (byte) ((pLen >>> 8) & 0xFF);
            System.arraycopy(payload, 0, f, 10, pLen);
            int crc = MaraProtClient.calcCrc16(f, 10 + pLen);
            f[10 + pLen] = (byte) (crc & 0xFF);
            f[11 + pLen] = (byte) ((crc >>> 8) & 0xFF);
            txToClient.write(f);
        }
    }
}
