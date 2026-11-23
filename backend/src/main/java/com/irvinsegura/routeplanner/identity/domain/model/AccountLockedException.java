package com.irvinsegura.routeplanner.identity.domain.model;

import com.irvinsegura.routeplanner.shared.domain.UnauthenticatedException;

public class AccountLockedException extends UnauthenticatedException {

    public AccountLockedException() {
        super("ACCOUNT_LOCKED", "Too many failed attempts; try again later");
    }
}
