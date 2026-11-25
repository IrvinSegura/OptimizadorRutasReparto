package com.irvinsegura.routeplanner.shared.storage;

import java.util.Arrays;

/**
 * The image formats people may upload, told apart by their first bytes rather than by what the client claims.
 */
public final class ImageTypes {

    private ImageTypes() {
    }

    /**
     * @return image/jpeg, image/png or image/webp, or null for anything else (SVG included: it can carry scripts)
     */
    public static String detect(byte[] content) {
        if (startsWith(content, 0xFF, 0xD8, 0xFF)) {
            return "image/jpeg";
        }
        if (startsWith(content, 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A)) {
            return "image/png";
        }
        if (content.length >= 12 && startsWith(content, 'R', 'I', 'F', 'F')
                && Arrays.equals(Arrays.copyOfRange(content, 8, 12), new byte[] {'W', 'E', 'B', 'P'})) {
            return "image/webp";
        }
        return null;
    }

    /**
     * The file extension for a type {@link #detect} returns.
     */
    public static String extension(String contentType) {
        return switch (contentType) {
            case "image/jpeg" -> "jpg";
            case "image/png" -> "png";
            case "image/webp" -> "webp";
            default -> throw new IllegalArgumentException("Not an accepted image type: " + contentType);
        };
    }

    private static boolean startsWith(byte[] content, int... prefix) {
        if (content.length < prefix.length) {
            return false;
        }
        for (int i = 0; i < prefix.length; i++) {
            if ((content[i] & 0xFF) != prefix[i]) {
                return false;
            }
        }
        return true;
    }
}
