package cz.maramat.model;

import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UnitConfigExtTest {

    @Test
    void decodeGetResponseParsesFieldsAndNegativeOffset() {
        byte[] resp = new byte[UnitConfigExt.WIRE_BYTES];
        resp[0] = 1; // layoutVersion
        resp[1] = 1; // EU DST
        ByteBuffer.wrap(resp).order(ByteOrder.LITTLE_ENDIAN).putShort(2, (short) -300); // UTC-05:00
        resp[4] = 1;
        resp[5] = 1;
        resp[6] = 1;
        resp[7] = 1; // 1.1.1.1
        resp[8] = UnitConfigExt.FLAG_GET_HAS_PW | UnitConfigExt.FLAG_GET_HAS_PIN;

        UnitConfigExt ext = new UnitConfigExt();
        ext.decodeGetResponse(resp);

        assertEquals(UnitConfigExt.DstRule.EU, ext.getDstRule());
        assertEquals(-300, ext.getUtcOffsetMin());
        assertEquals("1.1.1.1", ext.getDnsServer());
        assertTrue(ext.isAdminPasswordSetOnUnit());
        assertTrue(ext.isOperatorPinSetOnUnit());
        assertEquals(0, ext.getPendingSetFlags());
    }

    @Test
    void decodeGetResponseMapsZeroDnsToEmptyAutomatic() {
        byte[] resp = new byte[UnitConfigExt.WIRE_BYTES];
        resp[0] = 1;
        resp[1] = 0;
        ByteBuffer.wrap(resp).order(ByteOrder.LITTLE_ENDIAN).putShort(2, (short) 60);
        resp[8] = 0;

        UnitConfigExt ext = new UnitConfigExt();
        ext.decodeGetResponse(resp);

        assertEquals(UnitConfigExt.DstRule.NONE, ext.getDstRule());
        assertEquals(60, ext.getUtcOffsetMin());
        assertEquals("", ext.getDnsServer());
        assertFalse(ext.isAdminPasswordSetOnUnit());
        assertFalse(ext.isOperatorPinSetOnUnit());
    }

    @Test
    void encodeSetRequestOnlySetsChangedFlagsAndEnforcesLimits() {
        UnitConfigExt ext = new UnitConfigExt();
        ext.requestTimeZoneChange(120, UnitConfigExt.DstRule.EU);
        ext.requestDnsChange("8.8.4.4");
        String longPw = "abcdefghijklmnopqrstuvwxyz1234567890"; // 36 bytes -> truncated to 32
        ext.requestAdminPasswordChange(longPw);
        String longPin = "12345678901234567890"; // 20 bytes -> truncated to 16
        ext.requestOperatorPinChange(longPin);

        byte[] req = ext.encodeSetRequest();
        assertEquals(64, req.length);
        assertEquals(1, req[0]);
        assertEquals(1, req[1]);
        assertEquals(120, ByteBuffer.wrap(req).order(ByteOrder.LITTLE_ENDIAN).getShort(2));
        assertArrayEquals(new byte[]{8, 8, 4, 4}, Arrays.copyOfRange(req, 4, 8));
        assertEquals(
                UnitConfigExt.FLAG_SET_PW | UnitConfigExt.FLAG_SET_PIN | UnitConfigExt.FLAG_SET_TZ | UnitConfigExt.FLAG_SET_DNS,
                req[8] & 0xFF
        );
        assertEquals("abcdefghijklmnopqrstuvwxyz123456", new String(req, 10, 32, StandardCharsets.UTF_8));
        assertEquals("1234567890123456", new String(req, 42, 16, StandardCharsets.UTF_8));
    }

    @Test
    void encodeSetRequestSupportsSelectiveFlagsAndClear() {
        UnitConfigExt ext = new UnitConfigExt();
        ext.requestDnsChange(""); // automatic (0.0.0.0)
        ext.requestOperatorPinChange(""); // clear PIN

        byte[] req = ext.encodeSetRequest();
        assertEquals(UnitConfigExt.FLAG_SET_DNS | UnitConfigExt.FLAG_SET_PIN, req[8] & 0xFF);
        assertArrayEquals(new byte[4], Arrays.copyOfRange(req, 4, 8));
        assertEquals(0, req[42]);
        assertEquals(0, req[10]);
    }

    @Test
    void formatUtcOffsetCoversBounds() {
        assertEquals("UTC-12:00", UnitConfigExt.formatUtcOffset(-720));
        assertEquals("UTC-03:30", UnitConfigExt.formatUtcOffset(-210));
        assertEquals("UTC+00:00", UnitConfigExt.formatUtcOffset(0));
        assertEquals("UTC+01:00", UnitConfigExt.formatUtcOffset(60));
        assertEquals("UTC+05:45", UnitConfigExt.formatUtcOffset(345));
        assertEquals("UTC+14:00", UnitConfigExt.formatUtcOffset(840));
    }

    @Test
    void staticNetworkValidationRejectsInvalidIpMaskAndGateway() {
        assertNull(UnitConfigExt.validateStaticNetwork("192.168.1.77", "255.255.255.0", "192.168.1.1"));
        assertNull(UnitConfigExt.validateStaticNetwork("10.0.0.5", "255.0.0.0", "0.0.0.0"));

        assertNotNull(UnitConfigExt.validateStaticNetwork("192.168.1", "255.255.255.0", "192.168.1.1"));
        assertNotNull(UnitConfigExt.validateStaticNetwork("192.168.1.999", "255.255.255.0", "192.168.1.1"));
        assertNotNull(UnitConfigExt.validateStaticNetwork("0.0.0.0", "255.255.255.0", "192.168.1.1"));
        assertNotNull(UnitConfigExt.validateStaticNetwork("255.255.255.255", "255.255.255.0", "192.168.1.1"));
        assertNotNull(UnitConfigExt.validateStaticNetwork("127.0.0.1", "255.255.255.0", "127.0.0.2"));
        assertNotNull(UnitConfigExt.validateStaticNetwork("224.0.0.1", "255.255.255.0", "224.0.0.2"));

        // Non-contiguous or degenerate masks
        assertNotNull(UnitConfigExt.validateStaticNetwork("192.168.1.77", "255.255.0.255", "192.168.1.1"));
        assertNotNull(UnitConfigExt.validateStaticNetwork("192.168.1.77", "0.0.0.0", "192.168.1.1"));
        assertNotNull(UnitConfigExt.validateStaticNetwork("192.168.1.77", "255.255.255.255", "192.168.1.1"));

        // Network or broadcast host address
        assertNotNull(UnitConfigExt.validateStaticNetwork("192.168.1.0", "255.255.255.0", "192.168.1.1"));
        assertNotNull(UnitConfigExt.validateStaticNetwork("192.168.1.255", "255.255.255.0", "192.168.1.1"));

        // Gateway outside subnet or invalid
        assertNotNull(UnitConfigExt.validateStaticNetwork("192.168.1.77", "255.255.255.0", "10.0.0.1"));
        assertNotNull(UnitConfigExt.validateStaticNetwork("192.168.1.77", "255.255.255.0", "192.168.1.77"));
        assertNotNull(UnitConfigExt.validateStaticNetwork("192.168.1.77", "255.255.255.0", "bad.gw"));
    }

    @Test
    void dnsValidationChecksIpv4OrEmpty() {
        assertNull(UnitConfigExt.validateDnsServer(""));
        assertNull(UnitConfigExt.validateDnsServer("   "));
        assertNull(UnitConfigExt.validateDnsServer("0.0.0.0"));
        assertNull(UnitConfigExt.validateDnsServer("1.1.1.1"));
        assertNull(UnitConfigExt.validateDnsServer("192.168.1.1"));

        assertNotNull(UnitConfigExt.validateDnsServer("not-an-ip"));
        assertNotNull(UnitConfigExt.validateDnsServer("255.255.255.255"));
        assertNotNull(UnitConfigExt.validateDnsServer("224.0.0.1"));

        assertThrows(IllegalArgumentException.class, () -> {
            UnitConfigExt ext = new UnitConfigExt();
            ext.requestDnsChange("999.1.1.1");
            ext.encodeSetRequest();
        });
    }
}
