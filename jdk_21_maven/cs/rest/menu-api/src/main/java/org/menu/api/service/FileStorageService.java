package org.menu.api.service;

import org.menu.api.domain.StoredFile;
import org.menu.api.repository.StoredFileRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Keeps the bytes of accepted uploads, under names this class picks and within a fixed budget.
 *
 * <p>Nothing is written to disk: an upload becomes a row in the in-memory database. The name a
 * client sent is never used to build anything; it survives only as a column.
 *
 * <p>The store keeps at most {@code menu.pictures.max-files} rows and
 * {@code menu.pictures.max-bytes} bytes, and drops the oldest to stay inside both. Dropping the
 * oldest rather than refusing the newest is deliberate: a refusal would depend on how much had
 * already been uploaded, so the same request could get a different answer. A picture row whose
 * bytes have been evicted still reads back fine, because nothing here serves those bytes.
 */
@Service
@Transactional
public class FileStorageService {

    private static final Logger log = LoggerFactory.getLogger(FileStorageService.class);

    private final StoredFileRepository repository;
    private final int maxFiles;
    private final long maxBytes;

    public FileStorageService(StoredFileRepository repository,
                              @Value("${menu.pictures.max-files:200}") int maxFiles,
                              @Value("${menu.pictures.max-bytes:33554432}") long maxBytes) {
        this.repository = repository;
        this.maxFiles = maxFiles;
        this.maxBytes = maxBytes;
    }

    /** Stores the part and answers with the name it was stored under. */
    public String store(MultipartFile file) {
        byte[] content;
        try {
            content = file.getBytes();
        } catch (IOException e) {
            // Reading back a part the container already buffered cannot fail because of the
            // request, so this is a genuine bug and travels as one.
            throw new UncheckedIOException(e);
        }
        String storedName = storedName(file.getOriginalFilename());
        repository.save(new StoredFile(storedName, content, file.getContentType()));
        evictWhileOverBudget();
        return storedName;
    }

    /** Removes stored bytes. Bytes that are already gone are not an error. */
    public void delete(String storedName) {
        if (storedName == null || storedName.isBlank()) {
            return;
        }
        repository.deleteById(storedName);
    }

    /** Whether these bytes are still held. Nothing in the API exposes this; tests use it. */
    @Transactional(readOnly = true)
    public boolean exists(String storedName) {
        return storedName != null && repository.existsById(storedName);
    }

    @Transactional(readOnly = true)
    public int getStoredCount() {
        return (int) repository.count();
    }

    @Transactional(readOnly = true)
    public long getStoredBytes() {
        return repository.totalBytes();
    }

    /**
     * Drops the oldest rows until both limits hold again.
     *
     * <p>The row just written is never the one dropped: a single upload larger than the whole
     * budget would otherwise vanish before the response naming it had been built.
     */
    private void evictWhileOverBudget() {
        long count = repository.count();
        long bytes = repository.totalBytes();
        if (count <= 1 || (count <= maxFiles && bytes <= maxBytes)) {
            return;
        }
        List<String> oldestFirst = repository.namesOldestFirst();
        int dropped = 0;
        for (String name : oldestFirst) {
            if (count <= 1 || (count <= maxFiles && bytes <= maxBytes)) {
                break;
            }
            long size = repository.findById(name).map(StoredFile::getSize).orElse(0L);
            repository.deleteById(name);
            count--;
            bytes -= size;
            dropped++;
        }
        if (dropped > 0) {
            log.debug("evicted {} upload(s) to stay within {} files / {} bytes",
                    dropped, maxFiles, maxBytes);
        }
    }

    /**
     * {@code {timestamp}_{uuid}_{sanitised original}}: unique, ordered, and traceable back to
     * what the client called it without ever letting the client choose it.
     */
    private static String storedName(String originalName) {
        return System.currentTimeMillis() + "_" + UUID.randomUUID() + "_" + sanitise(originalName);
    }

    /** Keeps letters, digits, dot, dash and underscore. Everything else becomes an underscore. */
    private static String sanitise(String originalName) {
        if (originalName == null || originalName.isBlank()) {
            return "upload";
        }
        String cleaned = originalName.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9._-]", "_");
        // A run of dots collapses to one, so a stored name never contains "..".
        cleaned = cleaned.replaceAll("\\.{2,}", ".");
        // Leading dots would otherwise read oddly in a filePath.
        cleaned = cleaned.replaceAll("^\\.+", "");
        if (cleaned.isBlank()) {
            return "upload";
        }
        // The column is 200 characters, and the prefix takes about 50 of them.
        return cleaned.length() > 100 ? cleaned.substring(cleaned.length() - 100) : cleaned;
    }
}
