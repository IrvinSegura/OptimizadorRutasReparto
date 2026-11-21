package com.irvinsegura.routeplanner.dispatch.application;

import com.irvinsegura.routeplanner.dispatch.application.DispatchViews.ProofSummary;
import com.irvinsegura.routeplanner.dispatch.application.DispatchViews.ProofView;
import com.irvinsegura.routeplanner.dispatch.domain.model.DispatchStateException;
import com.irvinsegura.routeplanner.dispatch.domain.model.InvalidDispatchException;
import com.irvinsegura.routeplanner.dispatch.domain.model.Proof;
import com.irvinsegura.routeplanner.dispatch.domain.model.StopNotFoundException;
import com.irvinsegura.routeplanner.dispatch.domain.port.DispatchRepository;
import com.irvinsegura.routeplanner.dispatch.domain.port.DriverFileRepository;
import com.irvinsegura.routeplanner.dispatch.domain.port.DriverFileRepository.DriverFile;
import com.irvinsegura.routeplanner.dispatch.domain.port.ProofRepository;
import com.irvinsegura.routeplanner.shared.storage.FileStorage;
import com.irvinsegura.routeplanner.shared.storage.ImageTypes;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import java.net.URI;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Proof of delivery: the photos and signatures drivers upload, and how the office sees and reviews them.
 */
@Service
public class ProofService {

    public static final int MAX_FILE_BYTES = 4 * 1024 * 1024;

    private final DispatchRepository dispatch;
    private final ProofRepository proofRepository;
    private final DriverFileRepository files;
    private final FileStorage storage;
    private final FileLinks links;
    private final Clock clock;
    private final TransactionTemplate transactions;

    ProofService(DispatchRepository dispatch, ProofRepository proofRepository, DriverFileRepository files,
            FileStorage storage, FileLinks links, Clock clock, PlatformTransactionManager transactionManager) {
        this.dispatch = dispatch;
        this.proofRepository = proofRepository;
        this.files = files;
        this.storage = storage;
        this.links = links;
        this.clock = clock;
        this.transactions = new TransactionTemplate(transactionManager);
    }

    /**
     * The proof of a finished stop with links to its photos and signature that work for a few minutes.
     */
    @Transactional(readOnly = true)
    public ProofView proof(UUID stopId) {
        dispatch.findStop(stopId).orElseThrow(StopNotFoundException::new);
        Proof proof = proofRepository.findProof(stopId)
                .orElseThrow(() -> new DispatchStateException("NO_PROOF", "The stop has no proof yet"));
        List<UUID> ids = Stream.concat(proof.photoFileIds().stream(),
                Stream.ofNullable(proof.signatureFileId())).toList();
        Map<UUID, DriverFile> found = files.files(ids);
        URI signature = proof.signatureFileId() == null ? null : links.link(found.get(proof.signatureFileId()));
        List<URI> photos = proof.photoFileIds().stream().map(found::get).map(links::link).toList();
        return new ProofView(stopId, ProofSummary.of(proof), proof.point(), signature, photos);
    }

    @Transactional
    public void reviewProof(UUID stopId, UUID reviewedBy) {
        proofRepository.findProof(stopId).orElseThrow(StopNotFoundException::new);
        proofRepository.markProofReviewed(stopId, reviewedBy);
    }

    /**
     * Stores a photo or signature under the id the phone gave it; uploading the same id again changes nothing. The
     * storage call runs outside any transaction, so a slow bucket never holds a database connection.
     */
    public void upload(UUID driverId, UUID fileId, String contentType, byte[] content) {
        if (content.length == 0 || content.length > MAX_FILE_BYTES) {
            throw new InvalidDispatchException("A photo must be between 1 byte and %d MB"
                    .formatted(MAX_FILE_BYTES / 1024 / 1024));
        }
        String detected = ImageTypes.detect(content);
        if (detected == null || (contentType != null && !contentType.startsWith(detected))) {
            throw new InvalidDispatchException("Only JPEG, PNG or WebP images are accepted");
        }
        UUID organizationId = TenantContext.requireOrganizationId();
        Optional<DriverFile> existing = transactions.execute(status -> files.file(fileId));
        if (existing.isPresent()) {
            if (!existing.get().driverId().equals(driverId)) {
                throw new DispatchStateException("FILE_ID_TAKEN", "That file id is already used");
            }
            return;
        }
        String key = "%s/driver-files/%s".formatted(organizationId, fileId);
        // Stored first: a file row always points to something that exists
        storage.put(key, content, detected);
        transactions.executeWithoutResult(status -> files.insertIfAbsent(
                new DriverFile(fileId, driverId, key, detected, content.length, clock.instant())));
    }
}
