package com.irvinsegura.routeplanner.sales.domain.port;

import com.irvinsegura.routeplanner.sales.domain.model.AutoOrderOffer;
import com.irvinsegura.routeplanner.sales.domain.model.AutoOrderSettings;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AutoOrderRepository {

    Optional<AutoOrderSettings> settings();

    void saveSettings(AutoOrderSettings settings, Instant at);

    /** Whether this call started the automatic round of the delivery day; only one ever does. */
    boolean startRound(LocalDate deliveryDate, Instant at);

    /** Whether the offer was saved; false when the place already had one for that day. */
    boolean insertIfAbsent(AutoOrderOffer offer);

    List<AutoOrderOffer> day(LocalDate deliveryDate);

    /** The place's latest offer delivered on that day or later. */
    Optional<AutoOrderOffer> latestFrom(UUID locationId, LocalDate from);

    /** Locked until the transaction ends. */
    Optional<AutoOrderOffer> lock(UUID offerId);

    void answer(UUID offerId, AutoOrderOffer.Status status, List<Long> ordered, UUID orderId, String orderRef,
            Instant at);
}
