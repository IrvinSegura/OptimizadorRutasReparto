package com.irvinsegura.routeplanner.dispatch.domain.port;

import com.irvinsegura.routeplanner.dispatch.domain.model.Proof;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * The bound organization's proofs of delivery.
 */
public interface ProofRepository {

    void insertProof(Proof proof);

    Optional<Proof> findProof(UUID stopId);

    Map<UUID, Proof> proofsOf(Collection<UUID> stopIds);

    void markProofReviewed(UUID stopId, UUID by);
}
