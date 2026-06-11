package com.example.ptfg_lrf;

import java.util.Locale;

public class PtfgProtocol {

    // ─── Commands ─────────────────────────────────────────────────────────────
    // FA 01 FF 04 01 00 00 00 00 FF  — start continuous measurement
    public static final byte[] START_CONTINUOUS  = {(byte)0xFA, 0x01, (byte)0xFF, 0x04, 0x01, 0x00, 0x00, 0x00, 0x00, (byte)0xFF};
    // FA 01 FF 04 00 00 00 00 00 FE  — stop measurement
    public static final byte[] STOP_MEASUREMENT  = {(byte)0xFA, 0x01, (byte)0xFF, 0x04, 0x00, 0x00, 0x00, 0x00, 0x00, (byte)0xFE};

    // ─── CRC ──────────────────────────────────────────────────────────────────
    // CRC = sum of bytes[0..length-1] & 0xFF
    public static byte calculateCrc(byte[] data, int length) {
        int sum = 0;
        for (int i = 0; i < length; i++) sum += (data[i] & 0xFF);
        return (byte)(sum & 0xFF);
    }

    // ─── Validation ───────────────────────────────────────────────────────────
    // Response header: FB 03, then 7 payload bytes, then 1 CRC byte = 9 bytes total.
    public static boolean isValidResponse(byte[] data) {
        if (data == null || data.length < 9)       return false;
        if ((data[0] & 0xFF) != 0xFB)              return false;
        if ((data[1] & 0xFF) != 0x03)              return false;
        return calculateCrc(data, 8) == data[8];   // CRC covers bytes[0..7]
    }

    // ─── Distance extraction ──────────────────────────────────────────────────
    // Returns distance in metres, or -1 if packet is invalid, or -2 if validFlag==0.
    public static double extractDistance(byte[] data) {
        if (!isValidResponse(data)) return -1;

        // bytes[4..5] = validFlag (little-endian u16): non-zero means valid measurement
        int validFlag = (data[4] & 0xFF) | ((data[5] & 0xFF) << 8);
        if (validFlag == 0) return -2;  // LRF measured but found no valid target

        // bytes[6..7] = distance in decimetres (little-endian u16)
        int distanceDm = (data[6] & 0xFF) | ((data[7] & 0xFF) << 8);
        return distanceDm / 10.0;
    }

    // ─── Debug helper ─────────────────────────────────────────────────────────
    // Returns a human-readable decode of the 9-byte packet, ignoring CRC validity.
    public static String debugDecode(byte[] data) {
        if (data == null || data.length < 9) return "too short";

        byte computedCrc = calculateCrc(data, 8);
        boolean crcOk = (computedCrc == data[8]);

        int validFlag    = (data[4] & 0xFF) | ((data[5] & 0xFF) << 8);
        int distanceDm   = (data[6] & 0xFF) | ((data[7] & 0xFF) << 8);
        double distM     = distanceDm / 10.0;

        return String.format(Locale.US,
                "hdr=%02X%02X board=%02X type=%02X valid=%d dist=%d dm (%.1f m) crc=%s",
                data[0] & 0xFF, data[1] & 0xFF,
                data[2] & 0xFF, data[3] & 0xFF,
                validFlag, distanceDm, distM,
                crcOk ? "OK" : String.format(Locale.US, "FAIL(got %02X exp %02X)",
                        data[8] & 0xFF, computedCrc & 0xFF));
    }
}
