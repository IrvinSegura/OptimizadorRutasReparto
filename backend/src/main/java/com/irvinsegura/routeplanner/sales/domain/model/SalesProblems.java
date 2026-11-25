package com.irvinsegura.routeplanner.sales.domain.model;

import com.irvinsegura.routeplanner.shared.domain.ConflictException;
import com.irvinsegura.routeplanner.shared.domain.DomainException;
import com.irvinsegura.routeplanner.shared.domain.NotFoundException;

/** What can go wrong in pre-sales. */
public final class SalesProblems {

    private SalesProblems() {
    }

    /** 404: a visit plan, territory plan, route or visit that does not exist here. */
    public static class SalesNotFoundException extends NotFoundException {

        public SalesNotFoundException(String code, String message) {
            super(code, message);
        }
    }

    /** 409: the request clashes with what is going on, e.g. a territory already being solved. */
    public static class SalesConflictException extends ConflictException {

        public SalesConflictException(String code, String message) {
            super(code, message);
        }
    }

    /** 422: the request cannot be done as asked. */
    public static class InvalidSalesRequestException extends DomainException {

        public InvalidSalesRequestException(String code, String message) {
            super(code, message);
        }
    }
}
