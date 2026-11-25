package com.irvinsegura.routeplanner.shared.tenancy;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * The organization (tenant) the current code runs for. It is held in a scoped value, so it can neither leak into the
 * next task of a pooled thread nor change halfway through: it exists exactly while {@link #runAs} or
 * {@link #callAs} runs.
 * <p>
 * Every transaction copies it into the database session, where row-level security policies read it. Code that
 * touches organization data must therefore bind it <em>before</em> a transaction starts; without it those tables look
 * empty and reject writes.
 */
public final class TenantContext {

    private static final ScopedValue<UUID> ORGANIZATION = ScopedValue.newInstance();

    private TenantContext() {
    }

    public static Optional<UUID> currentOrganizationId() {
        return ORGANIZATION.isBound() ? Optional.of(ORGANIZATION.get()) : Optional.empty();
    }

    public static UUID requireOrganizationId() {
        return currentOrganizationId().orElseThrow(() -> new IllegalStateException("No organization is bound"));
    }

    public static void runAs(UUID organizationId, Runnable action) {
        ScopedValue.where(ORGANIZATION, Objects.requireNonNull(organizationId)).run(action);
    }

    public static <T> T callAs(UUID organizationId, Supplier<T> action) {
        return ScopedValue.where(ORGANIZATION, Objects.requireNonNull(organizationId)).call(action::get);
    }

    /**
     * Variant for code that throws checked exceptions, such as a servlet filter chain.
     */
    public static <T, X extends Throwable> T callChecked(UUID organizationId, ScopedValue.CallableOp<T, X> action)
            throws X {
        return ScopedValue.where(ORGANIZATION, Objects.requireNonNull(organizationId)).call(action);
    }
}
