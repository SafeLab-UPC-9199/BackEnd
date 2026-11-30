package com.test.backend.iam.interfaces.rest;

import com.test.backend.iam.domain.model.aggregates.User;
import com.test.backend.iam.domain.services.UserQueryService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class UsersControllerTest {

    private final UserQueryService queryService = mock(UserQueryService.class);
    private final UsersController controller = new UsersController(queryService);

    @AfterEach
    void tearDown() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void nonAdminIsForbiddenFromListingOrFetchingUsers() {
        var req = new MockHttpServletRequest();
        req.addHeader("X-User-Roles", "ROLE_USER");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(req));

        var ex1 = assertThrows(ResponseStatusException.class, controller::getAllUsers);
        assertEquals(HttpStatus.FORBIDDEN, ex1.getStatusCode());
        var ex2 = assertThrows(ResponseStatusException.class, () -> controller.getUserById(1L));
        assertEquals(HttpStatus.FORBIDDEN, ex2.getStatusCode());
        verifyNoInteractions(queryService);
    }

    @Test
    void adminCanListAndFetchUsers() {
        var req = new MockHttpServletRequest();
        req.addHeader("X-User-Roles", "ROLE_ADMIN");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(req));
        var user = new User("a@safelab.com", "pw", "A");
        user.setConfirmed(true);
        when(queryService.handle(any(com.test.backend.iam.domain.model.queries.GetAllUsersQuery.class)))
                .thenReturn(List.of(user));
        when(queryService.handle(any(com.test.backend.iam.domain.model.queries.GetUserByIdQuery.class)))
                .thenReturn(Optional.of(user));

        assertEquals(1, controller.getAllUsers().getBody().size());
        var fetched = controller.getUserById(1L).getBody();
        assertEquals("a@safelab.com", fetched.email());
        assertEquals(true, fetched.confirmed());
    }
}
