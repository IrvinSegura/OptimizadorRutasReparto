package com.irvinsegura.routeplanner.organizations.domain.model;

import com.irvinsegura.routeplanner.shared.domain.ForbiddenException;

/**
 * An organization keeps the owner who created it: nobody becomes owner, and the owner is never removed or demoted.
 */
public class OwnerIsPermanentException extends ForbiddenException {

    public OwnerIsPermanentException() {
        super("OWNER_IS_PERMANENT", "The owner of an organization cannot be changed or removed");
    }
}
