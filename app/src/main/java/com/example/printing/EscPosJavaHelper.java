package com.example.printing;

import java.io.IOException;
import java.io.OutputStream;

/**
 * Java ESC/POS stream helper for reliable Bluetooth thermal printer communication
 * across legacy and modern Android thermal printer models.
 */
public final class EscPosJavaHelper {
    private EscPosJavaHelper() {}

    public static void printRasterWithOptions(
            OutputStream out,
            byte[] rasterBytes,
            int copies,
            int densityLevel,
            boolean cutPaper
    ) throws IOException {
        byte[] initCmd = new byte[]{0x1B, 0x40}; // ESC @
        // ESC 7 n1 n2 n3: heating dots, heat time, heat interval (controls print darkness)
        int heatTime = densityLevel <= 1 ? 60 : (densityLevel >= 3 ? 130 : 95);
        byte[] densityCmd = new byte[]{0x1B, 0x37, 0x07, (byte) heatTime, 0x02};
        byte[] feedCmd = new byte[]{0x1B, 0x64, 0x04};
        byte[] cutCmd = new byte[]{0x1D, 0x56, 0x42, 0x00};

        int safeCopies = Math.max(1, Math.min(copies, 10));
        for (int i = 0; i < safeCopies; i++) {
            out.write(initCmd);
            out.write(densityCmd);

            int offset = 0;
            int chunkSize = 4096;
            while (offset < rasterBytes.length) {
                int len = Math.min(chunkSize, rasterBytes.length - offset);
                out.write(rasterBytes, offset, len);
                out.flush();
                offset += len;
            }

            out.write(feedCmd);
            if (cutPaper) {
                out.write(cutCmd);
            }
            out.flush();
        }
    }

    public static void writeTestCommand(OutputStream out, byte[] rasterBytes) throws IOException {
        printRasterWithOptions(out, rasterBytes, 1, 2, true);
    }
}
