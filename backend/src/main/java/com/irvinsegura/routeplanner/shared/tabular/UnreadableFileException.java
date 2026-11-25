package com.irvinsegura.routeplanner.shared.tabular;

import com.irvinsegura.routeplanner.shared.domain.DomainException;

public class UnreadableFileException extends DomainException {

    public UnreadableFileException(String message) {
        super("UNREADABLE_FILE", message);
    }
}
