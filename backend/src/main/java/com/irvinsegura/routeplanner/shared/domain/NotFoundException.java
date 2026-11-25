package com.irvinsegura.routeplanner.shared.domain;

/**
 * What the caller asked for does not exist, or belongs to another organization, which must look the same (404).
 */
public abstract class NotFoundException extends DomainException {

    protected NotFoundException(String code, String message) {
        super(code, message);
    }
}
