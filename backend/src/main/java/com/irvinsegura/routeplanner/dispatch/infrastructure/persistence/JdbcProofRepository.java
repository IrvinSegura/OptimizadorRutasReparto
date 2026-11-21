package com.irvinsegura.routeplanner.dispatch.infrastructure.persistence;

import static com.irvinsegura.routeplanner.dispatch.infrastructure.persistence.JdbcValues.instant;
import static com.irvinsegura.routeplanner.dispatch.infrastructure.persistence.JdbcValues.uuids;

import com.irvinsegura.routeplanner.dispatch.domain.model.PaymentMethod;
import com.irvinsegura.routeplanner.dispatch.domain.model.Proof;
import com.irvinsegura.routeplanner.dispatch.domain.port.ProofRepository;
import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Proofs of delivery in {@code proofs_of_delivery}.
 */
@Repository
class JdbcProofRepository implements ProofRepository {

    private static final String PROOF_COLUMNS = """
            stop_id, received_by, signature_file_id, photo_file_ids, returned_containers, amount_collected_cents,
            payment_method, ST_Y(point::geometry) AS lat, ST_X(point::geometry) AS lon, distance_to_customer_m,
            outside_geofence, recorded_at, reviewed_at, reviewed_by""";

    private final JdbcClient jdbc;

    JdbcProofRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void insertProof(Proof proof) {
        Map<String, Object> params = new HashMap<>();
        params.put("stopId", proof.stopId());
        params.put("organizationId", TenantContext.requireOrganizationId());
        params.put("receivedBy", proof.receivedBy());
        params.put("signature", proof.signatureFileId());
        params.put("photos", proof.photoFileIds().toArray(UUID[]::new));
        params.put("containers", proof.returnedContainers());
        params.put("amount", proof.amountCollectedCents());
        params.put("method", proof.paymentMethod() == null ? null : proof.paymentMethod().name());
        params.put("lat", proof.point() == null ? null : proof.point().latitude());
        params.put("lon", proof.point() == null ? null : proof.point().longitude());
        params.put("distance", proof.distanceToCustomerMeters());
        params.put("outside", proof.outsideGeofence());
        params.put("recordedAt", Timestamp.from(proof.recordedAt()));
        jdbc.sql("""
                        INSERT INTO proofs_of_delivery (stop_id, organization_id, received_by, signature_file_id,
                            photo_file_ids, returned_containers, amount_collected_cents, payment_method, point,
                            distance_to_customer_m, outside_geofence, recorded_at)
                        VALUES (:stopId, :organizationId, :receivedBy, :signature, :photos, :containers, :amount,
                            :method,
                            CASE WHEN CAST(:lat AS double precision) IS NULL THEN NULL
                                 ELSE ST_SetSRID(ST_MakePoint(:lon, :lat), 4326)::geography END,
                            :distance, :outside, :recordedAt)
                        """)
                .params(params)
                .update();
    }

    @Override
    public Optional<Proof> findProof(UUID stopId) {
        return jdbc.sql("SELECT " + PROOF_COLUMNS + " FROM proofs_of_delivery WHERE stop_id = :stopId")
                .param("stopId", stopId)
                .query(JdbcProofRepository::mapProof)
                .optional();
    }

    @Override
    public Map<UUID, Proof> proofsOf(Collection<UUID> stopIds) {
        Map<UUID, Proof> proofs = new HashMap<>();
        if (stopIds.isEmpty()) {
            return proofs;
        }
        jdbc.sql("SELECT " + PROOF_COLUMNS + " FROM proofs_of_delivery WHERE stop_id IN (:stopIds)")
                .param("stopIds", stopIds)
                .query(JdbcProofRepository::mapProof)
                .list()
                .forEach(proof -> proofs.put(proof.stopId(), proof));
        return proofs;
    }

    @Override
    public void markProofReviewed(UUID stopId, UUID by) {
        jdbc.sql("UPDATE proofs_of_delivery SET reviewed_at = now(), reviewed_by = :by WHERE stop_id = :stopId")
                .param("by", by)
                .param("stopId", stopId)
                .update();
    }

    private static Proof mapProof(ResultSet rs, int row) throws SQLException {
        String method = rs.getString("payment_method");
        double lat = rs.getDouble("lat");
        GeoPoint point = rs.wasNull() ? null : new GeoPoint(lat, rs.getDouble("lon"));
        return new Proof(rs.getObject("stop_id", UUID.class), rs.getString("received_by"),
                rs.getObject("signature_file_id", UUID.class), uuids(rs.getArray("photo_file_ids")),
                rs.getInt("returned_containers"), rs.getLong("amount_collected_cents"),
                method == null ? null : PaymentMethod.valueOf(method), point,
                rs.getObject("distance_to_customer_m", Integer.class), rs.getBoolean("outside_geofence"),
                instant(rs, "recorded_at"), instant(rs, "reviewed_at"), rs.getObject("reviewed_by", UUID.class));
    }
}
