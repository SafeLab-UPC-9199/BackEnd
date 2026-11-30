package com.test.backend.iam.interfaces.rest.transform;

import com.test.backend.iam.domain.model.commands.SignUpCommand;
import com.test.backend.iam.domain.model.valueobjects.Roles;
import com.test.backend.iam.interfaces.rest.resources.SignUpResource;

import java.util.List;

public class SignUpCommandFromResourceAssembler {
    public static SignUpCommand toCommandFromResource(SignUpResource resource) {
        return new SignUpCommand(
                resource.email(),
                resource.password(),
                resource.fullName(),
                List.of(Roles.ROLE_USER)
        );
    }
}
