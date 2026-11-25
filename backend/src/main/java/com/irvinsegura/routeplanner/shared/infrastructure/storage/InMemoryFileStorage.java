package com.irvinsegura.routeplanner.shared.infrastructure.storage;

import com.irvinsegura.routeplanner.shared.storage.FileStorage;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Files kept in this process only, for tests and demos without a storage service. Its links point nowhere.
 */
public class InMemoryFileStorage implements FileStorage {

    private final Map<String, byte[]> files = new ConcurrentHashMap<>();

    @Override
    public void put(String key, byte[] content, String contentType) {
        files.put(key, content.clone());
    }

    @Override
    public boolean exists(String key) {
        return files.containsKey(key);
    }

    @Override
    public URI downloadLink(String key, Duration validFor) {
        return URI.create("memory://files/" + URLEncoder.encode(key, StandardCharsets.UTF_8));
    }

    public Optional<byte[]> content(String key) {
        return Optional.ofNullable(files.get(key)).map(byte[]::clone);
    }
}
