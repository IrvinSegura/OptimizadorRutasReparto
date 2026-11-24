package com.irvinsegura.routeplanner.organizations.domain.model;

import com.irvinsegura.routeplanner.shared.domain.DomainException;

public class InvalidSettingsException extends DomainException {

    public InvalidSettingsException(String message) {
        super("INVALID_SETTINGS", message);
    }
}
