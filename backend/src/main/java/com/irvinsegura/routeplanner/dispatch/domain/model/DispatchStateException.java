package com.irvinsegura.routeplanner.dispatch.domain.model;

import com.irvinsegura.routeplanner.shared.domain.ConflictException;

/**
 * The route or stop is not in a state that allows it. The code says which, so the driver app can explain it.
 */
public class DispatchStateException extends ConflictException {

    public DispatchStateException(String code, String message) {
        super(code, message);
    }
}
