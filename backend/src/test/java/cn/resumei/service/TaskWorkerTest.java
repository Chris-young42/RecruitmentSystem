package cn.resumei.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import cn.resumei.Core;
import cn.resumei.repository.TaskRepository;
import cn.resumei.repository.TaskRepository.Pending;
import cn.resumei.support.DataCipher;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

class TaskWorkerTest {
  private final DataCipher cipher = mock(DataCipher.class);
  private final TaskRepository tasks = mock(TaskRepository.class);
  private final TaskService service = mock(TaskService.class);
  private final MatchingService matching = mock(MatchingService.class);
  private final PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
  private final TaskWorker worker =
      new TaskWorker(cipher, tasks, service, matching, new TransactionTemplate(transactions));

  @Test
  void databaseFailureDuringClaimDoesNotExhaustPermits() {
    when(tasks.pending(4)).thenThrow(new IllegalStateException("test outage"));
    for (int i = 0; i < 8; i++) assertThrows(IllegalStateException.class, worker::tick);
    verify(tasks, times(8)).pending(4);
  }

  @Test
  void fillsAllFreeSlotsAndDoesNotPollWhileSaturated() throws Exception {
    var started = new CountDownLatch(4);
    var finish = new CountDownLatch(1);
    var batch =
        List.of(
            new Pending(1, "JOB", 1, 0, 0),
            new Pending(2, "JOB", 2, 0, 0),
            new Pending(3, "JOB", 3, 0, 0),
            new Pending(4, "JOB", 4, 0, 0));
    when(tasks.pending(4)).thenReturn(batch);
    when(tasks.claim(any())).thenReturn(true);
    when(service.run(eq("JOB"), anyLong(), anyString()))
        .thenAnswer(
            t -> {
              started.countDown();
              assertTrue(finish.await(5, TimeUnit.SECONDS));
              return Core.obj();
            });
    try {
      worker.tick();
      assertTrue(started.await(3, TimeUnit.SECONDS));
      worker.tick();
      verify(tasks, times(1)).pending(anyInt());
      verify(tasks, times(4)).claim(any());
    } finally {
      finish.countDown();
    }
    verify(tasks, timeout(3000).times(4)).complete(any(), anyLong(), eq(1L));
  }

  @Test
  void manualRetryResetsBudgetWithoutReusingAnOldWorkersVersion() {
    when(matching.calculate(4, "task-7")).thenThrow(new Core.Problem(503, "超时"));
    worker.process(new Pending(7, "MATCH", 4, 0, 10));
    verify(tasks).fail("WAITING", "超时", 7, 11);
  }

  @Test
  void reclaimedTaskCannotOverwriteCurrentMatch() {
    var result = new MatchingService.Calculation(4, "PARTIAL", Core.obj(), null);
    when(matching.calculate(4, "task-7")).thenReturn(result);
    when(cipher.seal(anyString())).thenReturn("encrypted");
    when(tasks.complete("encrypted", 7, 1)).thenReturn(0);
    worker.process(new Pending(7, "MATCH", 4, 0, 0));
    verify(matching, never()).publish(any());
    verify(tasks, never()).markReportError(anyLong());
  }

  @Test
  void expiredFailureCannotMarkAFreshAttemptAsError() {
    when(matching.calculate(4, "task-7")).thenThrow(new Core.Problem(503, "未配置"));
    worker.process(new Pending(7, "MATCH", 4, 0, 0));
    verify(tasks).fail("FAILED", "未配置", 7, 1);
    verify(tasks, never()).markReportError(anyLong());
  }

  @Test
  void timeoutsRetryTwiceThenMarkOnlyTheOwnedReport() {
    when(matching.calculate(4, "task-7")).thenThrow(new Core.Problem(503, "超时"));
    when(tasks.fail(anyString(), eq("超时"), eq(7L), anyLong())).thenReturn(1);
    for (int attempt = 1; attempt <= 3; attempt++)
      worker.process(new Pending(7, "MATCH", 4, (int) (attempt - 1), attempt - 1));
    verify(tasks, times(2)).fail(eq("WAITING"), eq("超时"), eq(7L), anyLong());
    verify(tasks).fail("FAILED", "超时", 7, 3);
    verify(tasks).markReportError(4);
  }

  @Test
  void publishingAndFinishingTheTaskCommitTogether() {
    var status = mock(TransactionStatus.class);
    when(transactions.getTransaction(any())).thenReturn(status);
    var result = new MatchingService.Calculation(4, "PARTIAL", Core.obj(), null);
    when(matching.calculate(4, "task-7")).thenReturn(result);
    when(cipher.seal(anyString())).thenReturn("encrypted");
    when(tasks.complete("encrypted", 7, 1)).thenReturn(1);
    worker.process(new Pending(7, "MATCH", 4, 0, 0));
    var order = inOrder(tasks, matching, transactions);
    order.verify(matching).calculate(4, "task-7");
    order.verify(transactions).getTransaction(any());
    order.verify(tasks).complete("encrypted", 7, 1);
    order.verify(matching).publish(result);
    order.verify(transactions).commit(status);
  }
}
