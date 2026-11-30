package com.test.backend.labs.application.internal.queryservices;

import com.test.backend.automation.domain.model.aggregates.UserProfile;
import com.test.backend.automation.domain.model.entities.LabUserAccess;
import com.test.backend.automation.domain.model.entities.Role;
import com.test.backend.labs.domain.model.aggregates.Laboratory;
import com.test.backend.labs.domain.model.queries.GetAllLaboratoriesQuery;
import com.test.backend.labs.domain.model.queries.GetLaboratoryByIdQuery;
import com.test.backend.labs.infrastructure.persistence.jpa.repositories.LaboratoryRepository;
import com.test.backend.shared.application.CurrentWorkspaceService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LaboratoryQueryServiceImplTest {

    @Mock
    private LaboratoryRepository laboratoryRepository;

    @Mock
    private CurrentWorkspaceService currentWorkspaceService;

    @InjectMocks
    private LaboratoryQueryServiceImpl service;

    @Test
    void nonAdminCreatorReadsOwnLabViaLabAccess() {
        var operatorRole = new Role();
        operatorRole.setName("Operator");

        var lab = new Laboratory();
        ReflectionTestUtils.setField(lab, "id", 14L);
        lab.setName("QA Lab");

        var profile = new UserProfile();
        profile.setWorkspaceId(3L);
        profile.setRole(operatorRole);
        profile.getLabAccesses().add(new LabUserAccess(profile, lab));

        when(currentWorkspaceService.getCurrentUserProfile()).thenReturn(Optional.of(profile));
        when(laboratoryRepository.findByWorkspaceId(3L)).thenReturn(List.of(lab));
        when(laboratoryRepository.findByIdAndWorkspaceId(14L, 3L)).thenReturn(Optional.of(lab));

        var list = service.handle(new GetAllLaboratoriesQuery());
        assertEquals(1, list.size());
        assertEquals(14L, list.get(0).getId());

        var single = service.handle(new GetLaboratoryByIdQuery(14L));
        assertTrue(single.isPresent());
        assertEquals("QA Lab", single.get().getName());
    }
}
