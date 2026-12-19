package cn.resumei.repository;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionSynchronizationUtils;

class ResumeFileStoreTest {
  @TempDir Path temp;
  private ResumeFileStore files;
  private final byte[] data = {17, 21, 0, 9};

  @BeforeEach
  void before() {
    files = new ResumeFileStore(temp.toString());
    TransactionSynchronizationManager.initSynchronization();
  }

  @AfterEach
  void after() {
    TransactionSynchronizationManager.clearSynchronization();
  }

  @Test
  void removesOnlyUncommittedUpload() throws Exception {
    Files.write(temp.resolve("existing.pdf"), data);
    files.create("pending.pdf", data);
    assertArrayEquals(data, files.read("pending.pdf"));
    TransactionSynchronizationUtils.triggerAfterCompletion(
        TransactionSynchronization.STATUS_ROLLED_BACK);
    assertFalse(Files.exists(temp.resolve("pending.pdf")));
    assertArrayEquals(data, files.read("existing.pdf"));
  }

  @Test
  void keepsCommittedFile() throws Exception {
    files.create("resume.pdf", data);
    TransactionSynchronizationUtils.triggerAfterCompletion(
        TransactionSynchronization.STATUS_COMMITTED);
    assertArrayEquals(data, files.read("resume.pdf"));
  }

  @Test
  void rejectsKeysOutsideStorageFolder() {
    assertThrows(IllegalArgumentException.class, () -> files.read("../other.pdf"));
    assertThrows(IllegalArgumentException.class, () -> files.create("sub/../other.pdf", data));
  }
}
