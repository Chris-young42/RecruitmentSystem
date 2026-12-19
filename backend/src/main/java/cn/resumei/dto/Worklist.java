package cn.resumei.dto;

import java.util.List;

/** Counts cover every accessible job version, independent of list filters. */
public record Worklist(
    long total,
    long active,
    Queue screening,
    Queue scheduling,
    Queue verification,
    long scheduled,
    List<Interview> interviews) {
  public record Queue(long count, Long firstId) {}

  public record Interview(
      long applicationId,
      String title,
      String company,
      String scheduled,
      String mode,
      boolean past) {}
}
