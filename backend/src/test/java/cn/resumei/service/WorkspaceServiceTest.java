package cn.resumei.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import cn.resumei.Core;
import cn.resumei.dto.Worklist.Queue;
import cn.resumei.repository.WorkspaceRepository;
import cn.resumei.repository.WorkspaceRepository.Stage;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

class WorkspaceServiceTest {
  private final WorkspaceRepository repository = mock(WorkspaceRepository.class);
  private final WorkspaceService workspace = new WorkspaceService(repository);

  private void as(String role) {
    SecurityContextHolder.getContext()
        .setAuthentication(
            UsernamePasswordAuthenticationToken.authenticated(
                "81", null, List.of(new SimpleGrantedAuthority("ROLE_" + role))));
  }

  @AfterEach
  void clear() {
    SecurityContextHolder.clearContext();
  }

  @Test
  void accountScopeAndActiveCountAreIndependentOfPagination() {
    as("CANDIDATE");
    when(repository.stages(true, 81))
        .thenReturn(
            List.of(
                new Stage("APPLIED", 10, 7),
                new Stage("SCHEDULED", 3, 10),
                new Stage("HIRED", 2, 3),
                new Stage("WITHDRAWN", 4, 12),
                new Stage("REJECTED", 3, 21),
                new Stage("PASSED", 3, 22)));
    when(repository.verification(true, 81)).thenReturn(new Queue(2, 7L));
    var work = workspace.current();
    assertEquals(25, work.total());
    assertEquals(16, work.active());
    assertEquals(3, work.scheduled());
    assertEquals(2, work.verification().count());
    assertNull(work.scheduling().firstId());
    verify(repository).interviews(eq(true), eq(81L), any());
  }

  @Test
  void employerKeepsScopeAndSkipsUnusedInterviewQuery() {
    as("EMPLOYER");
    when(repository.stages(false, 81)).thenReturn(List.of(new Stage("SCREENED", 4, 15)));
    when(repository.verification(false, 81)).thenReturn(new Queue(0, null));
    var work = workspace.current();
    assertEquals(15L, work.scheduling().firstId());
    assertTrue(work.interviews().isEmpty());
    verify(repository, never()).interviews(anyBoolean(), anyLong(), any());
  }

  @Test
  void adminCannotReadIndividualWorklists() {
    as("ADMIN");
    assertEquals(403, assertThrows(Core.Problem.class, workspace::current).code);
    verifyNoInteractions(repository);
  }
}
