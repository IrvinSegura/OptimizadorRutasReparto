package com.irvinsegura.routeplanner.shared.storage;

import java.net.URI;
import java.time.Duration;

/**
 * Object storage for files people upload: delivery photos, signatures, imports. Keys are paths inside one bucket;
 * callers start them with the organization id, so nothing of one organization can be named from another's key.
 */
public interface FileStorage {

    /**
     * Stores the content under the key, replacing what was there: saving the same file twice is harmless.
     */
    void put(String key, byte[] content, String contentType);

    boolean exists(String key);

    /**
     * A link that downloads the file without credentials until it expires, for an {@code <img>} in the panel.
     */
    URI downloadLink(String key, Duration validFor);
}
