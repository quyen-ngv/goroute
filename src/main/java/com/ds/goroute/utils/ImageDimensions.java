package com.ds.goroute.utils;

import java.nio.charset.StandardCharsets;

/**
 * Reads an image's pixel size from its header bytes, as a viewer shows it: the EXIF orientation
 * of a JPEG or WebP is applied, so a portrait phone photo stored sideways reports portrait.
 *
 * <p>Reads JPEG, PNG, GIF and WebP, which is everything the upload pipeline stores. No pixels are
 * decoded, so the first part of a file is usually enough.
 */
public final class ImageDimensions {
    private ImageDimensions() {
    }

    /** Width and height in pixels, both above zero. */
    public record Size(int width, int height) {
    }

    /**
     * The size of the image starting at {@code data[0]}; null when the format is not one this
     * reads, or the bytes end before the size (or, for WebP, the orientation) is reached.
     */
    public static Size read(byte[] data) {
        if (data == null || data.length < 12) return null;
        try {
            Size size;
            if (u8(data, 0) == 0xFF && u8(data, 1) == 0xD8) {
                size = jpeg(data);
            } else if (u8(data, 0) == 0x89 && ascii(data, 1, "PNG")) {
                size = data.length < 24 ? null : new Size(be32(data, 16), be32(data, 20));
            } else if (ascii(data, 0, "GIF8")) {
                size = new Size(le16(data, 6), le16(data, 8));
            } else if (ascii(data, 0, "RIFF") && ascii(data, 8, "WEBP")) {
                size = webp(data);
            } else {
                return null;
            }
            return size == null || size.width() <= 0 || size.height() <= 0 ? null : size;
        } catch (ArrayIndexOutOfBoundsException truncated) {
            return null;
        }
    }

    private static Size jpeg(byte[] data) {
        int orientation = 1;
        int offset = 2;
        while (offset + 4 <= data.length) {
            if (u8(data, offset) != 0xFF) return null;
            int marker = u8(data, offset + 1);
            if (marker == 0xFF) {
                // Fill byte before a marker.
                offset++;
                continue;
            }
            // Markers without a length: restart markers and TEM.
            if ((marker >= 0xD0 && marker <= 0xD7) || marker == 0x01) {
                offset += 2;
                continue;
            }
            // Start of scan: the frame header always comes before it.
            if (marker == 0xDA || marker == 0xD9) return null;
            int length = be16(data, offset + 2);
            if (length < 2) return null;
            int body = offset + 4;
            if (marker == 0xE1 && ascii(data, body, "Exif") && body + 6 < data.length) {
                orientation = tiffOrientation(data, body + 6, offset + 2 + length);
            } else if (marker >= 0xC0 && marker <= 0xCF && marker != 0xC4 && marker != 0xC8 && marker != 0xCC) {
                return oriented(be16(data, body + 3), be16(data, body + 1), orientation);
            }
            offset += 2 + length;
        }
        return null;
    }

    private static Size webp(byte[] data) {
        if (ascii(data, 12, "VP8 ")) {
            if (u8(data, 23) != 0x9D || u8(data, 24) != 0x01 || u8(data, 25) != 0x2A) return null;
            return new Size(le16(data, 26) & 0x3FFF, le16(data, 28) & 0x3FFF);
        }
        if (ascii(data, 12, "VP8L")) {
            if (u8(data, 20) != 0x2F) return null;
            long bits = le32(data, 21);
            return new Size((int) (bits & 0x3FFF) + 1, (int) ((bits >> 14) & 0x3FFF) + 1);
        }
        if (!ascii(data, 12, "VP8X")) return null;
        int width = le24(data, 24) + 1;
        int height = le24(data, 27) + 1;
        boolean hasExif = (u8(data, 20) & 0x08) != 0;
        if (!hasExif) return new Size(width, height);

        // The EXIF chunk sits after the image data, so it needs the whole file.
        long fileLength = le32(data, 4) + 8;
        int offset = 12;
        while (offset + 8 <= data.length) {
            long chunkLength = le32(data, offset + 4);
            int body = offset + 8;
            if (ascii(data, offset, "EXIF")) {
                long end = Math.min(body + chunkLength, data.length);
                int tiff = ascii(data, body, "Exif") ? body + 6 : body;
                return oriented(width, height, tiffOrientation(data, tiff, (int) end));
            }
            long next = body + chunkLength + (chunkLength & 1);
            if (next > data.length) break;
            offset = (int) next;
        }
        // Flagged but absent in a complete file: upright. In a partial file: not known yet.
        return data.length >= fileLength ? new Size(width, height) : null;
    }

    /** The EXIF orientation (1-8) of the TIFF block at {@code start}; 1 when it has none. */
    private static int tiffOrientation(byte[] data, int start, int end) {
        try {
            boolean little;
            if (ascii(data, start, "II")) {
                little = true;
            } else if (ascii(data, start, "MM")) {
                little = false;
            } else {
                return 1;
            }
            long ifd = start + u32(data, start + 4, little);
            if (ifd + 2 > end) return 1;
            int entries = u16(data, (int) ifd, little);
            for (int index = 0; index < entries; index++) {
                int entry = (int) ifd + 2 + index * 12;
                if (entry + 12 > end) return 1;
                if (u16(data, entry, little) == 0x0112) {
                    int value = u16(data, entry + 8, little);
                    return value >= 1 && value <= 8 ? value : 1;
                }
            }
        } catch (ArrayIndexOutOfBoundsException truncated) {
            // A cut-off EXIF block: treat as upright.
        }
        return 1;
    }

    /** Orientations 5-8 turn the picture a quarter, which swaps the sides. */
    private static Size oriented(int width, int height, int orientation) {
        return orientation >= 5 ? new Size(height, width) : new Size(width, height);
    }

    private static boolean ascii(byte[] data, int offset, String text) {
        byte[] expected = text.getBytes(StandardCharsets.US_ASCII);
        if (offset < 0 || offset + expected.length > data.length) return false;
        for (int index = 0; index < expected.length; index++) {
            if (data[offset + index] != expected[index]) return false;
        }
        return true;
    }

    private static int u8(byte[] data, int offset) {
        return data[offset] & 0xFF;
    }

    private static int be16(byte[] data, int offset) {
        return (u8(data, offset) << 8) | u8(data, offset + 1);
    }

    private static int be32(byte[] data, int offset) {
        return (be16(data, offset) << 16) | be16(data, offset + 2);
    }

    private static int le16(byte[] data, int offset) {
        return u8(data, offset) | (u8(data, offset + 1) << 8);
    }

    private static int le24(byte[] data, int offset) {
        return le16(data, offset) | (u8(data, offset + 2) << 16);
    }

    private static long le32(byte[] data, int offset) {
        return (le16(data, offset) | ((long) le16(data, offset + 2) << 16)) & 0xFFFFFFFFL;
    }

    private static int u16(byte[] data, int offset, boolean little) {
        return little ? le16(data, offset) : be16(data, offset);
    }

    private static long u32(byte[] data, int offset, boolean little) {
        return little ? le32(data, offset) : be32(data, offset) & 0xFFFFFFFFL;
    }
}
