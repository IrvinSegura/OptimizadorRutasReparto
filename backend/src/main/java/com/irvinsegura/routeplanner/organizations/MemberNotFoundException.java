package com.irvinsegura.routeplanner.organizations;

import com.irvinsegura.routeplanner.shared.domain.NotFoundException;

public class MemberNotFoundException extends NotFoundException {

    public MemberNotFoundException() {
        super("MEMBER_NOT_FOUND", "This person is not a member of the organization");
    }
}
