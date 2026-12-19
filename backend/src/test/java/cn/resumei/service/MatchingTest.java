package cn.resumei.service;

import static org.junit.jupiter.api.Assertions.*;

import cn.resumei.Core;
import java.time.YearMonth;
import java.util.List;
import org.junit.jupiter.api.Test;

class MatchingTest {
  @Test
  void salaryRanges() {
    for (String offer : List.of("15-20K", "1.5万–2万", "15k～20k", "15000-20000", "15千至20千元"))
      assertTrue(MatchingService.salary(offer, 17000, 21000), offer);
    for (String offer : List.of("25k-30k", "年薪 15-20万", "面议", "20K-15K"))
      assertFalse(MatchingService.salary(offer, 17000, 21000), offer);
  }

  @Test
  void documentExample() {
    Double[] scores = {2.0 / 3, 0.9, 0.75, 1.0};
    assertEquals(
        "80.83", MatchingService.score(Core.json("[35,25,20,20]"), scores).toPlainString());
    assertEquals(
        "82.00", MatchingService.score(Core.json("[30,30,20,20]"), scores).toPlainString());
  }

  @Test
  void overlappingWorkMonths() {
    assertEquals(
        36,
        MatchingService.months(List.of("2021.01-2022.12", "2022-10至今"), YearMonth.of(2023, 12)));
  }

  @Test
  void vectors() {
    assertThrows(
        Core.Problem.class, () -> MatchingService.cosine(new double[] {0}, new double[] {1}));
    assertEquals(0, MatchingService.cosine(new double[] {-1}, new double[] {1}));
  }

  @Test
  void invalidWeights() {
    assertThrows(Core.Problem.class, () -> RuleService.checkWeights(Core.json("[35,25,19,20]")));
  }
}
