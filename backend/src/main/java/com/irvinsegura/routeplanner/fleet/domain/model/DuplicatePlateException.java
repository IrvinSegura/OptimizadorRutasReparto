package com.irvinsegura.routeplanner.fleet.domain.model;

import com.irvinsegura.routeplanner.shared.domain.ConflictException;

public class DuplicatePlateException extends ConflictException {

    public DuplicatePlateException(String plate) {
        super("DUPLICATE_PLATE", "Another vehicle already has the plate " + plate);
    }
}
