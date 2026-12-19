package cn.resumei.repository;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Repository
public class ResumeFileStore {
  private final Path folder;

  public ResumeFileStore(@Value("${RESUME_DIR:/data/resumes}") String dir) {
    folder = Path.of(dir).toAbsolutePath().normalize();
  }

  private Path path(String key) {
    var file = folder.resolve(key).normalize();
    if (!folder.equals(file.getParent()) || !file.getFileName().toString().equals(key))
      throw new IllegalArgumentException("文件索引无效");
    return file;
  }

  public byte[] read(String key) throws IOException {
    return Files.readAllBytes(path(key));
  }

  public void create(String key, byte[] encrypted) throws IOException {
    if (!TransactionSynchronizationManager.isSynchronizationActive())
      throw new IllegalStateException("缺少简历保存事务");
    Files.createDirectories(folder);
    Path file = path(key);
    try (var stream = Files.newOutputStream(file, StandardOpenOption.CREATE_NEW)) {
      TransactionSynchronizationManager.registerSynchronization(
          new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
              if (status == STATUS_ROLLED_BACK) {
                try {
                  Files.deleteIfExists(file);
                } catch (IOException e) {
                  org.slf4j.LoggerFactory.getLogger(ResumeFileStore.class)
                      .warn("简历保存已回滚，未能清理文件 {}", key);
                }
              }
            }
          });
      stream.write(encrypted);
    }
  }
}
