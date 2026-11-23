package com.irvinsegura.routeplanner.identity.domain.model;

import com.irvinsegura.routeplanner.shared.domain.DomainException;

/**
 * An account is created, or the terms accepted, without agreeing to the terms of service in force.
 */
public class TermsNotAcceptedException extends DomainException {

    public TermsNotAcceptedException(String message) {
        super("TERMS_NOT_ACCEPTED", message);
    }
}
