import { describe, it, expect } from 'vitest';
import { breakdown, highlightIds, locationLabel } from './report';

describe('匹配报告', () => {
  it('区分硬性技能、低相似度、缺失字段与工作日期', () => {
    const missing = { value: 0, judgment: '简历中未提及' };
    const report = {
      fieldTypes: ['技能'],
      hardSkills: true,
      details: {
        weights: [35, 25, 20, 20],
        scores: [0, 0, 0, 0],
        items: [
          { dimension: -1, value: 1, judgment: '满足' },
          { dimension: 0, value: 0, judgment: '未找到足够依据', similarity: 0.407370205 },
          { dimension: 1, ...missing },
          { dimension: 2, value: 0, judgment: '未找到明确起止月份' },
          { dimension: 3, ...missing, requirement: '后端开发' },
          { dimension: 3, ...missing, requirement: '15000–22000 元/月' },
        ],
      },
    };
    const rows = breakdown(report);
    expect(rows[0].reason).toMatch(/只算加分技能.*40.74%.*60%/);
    expect(rows[1].reason).toContain('缺少项目字段');
    expect(rows[2].reason).toContain('缺少工作字段');
    expect(rows[3].reason).toContain('缺少岗位、薪资字段');
    report.fieldTypes.push('工作');
    expect(breakdown(report)[2].reason).toContain('起止年月');
  });
  it('从旧报告提取重点，避免混淆 J1 和 J10', () => {
    const details = {
      items: ['J1', 'J10'].map((id) => ({ id, requirement: 'Java', judgment: '满足' })),
      summary: 'Java：满足（J10，依据 [12]）',
    };
    expect([...highlightIds(details)]).toEqual(['J10']);
    expect([...highlightIds({ ...details, highlightIds: ['J1'] })]).toEqual(['J1']);
  });
  it('按来源显示原文页码和字序，手工补充无页码', () => {
    expect(locationLabel({ block_no: 2, start_pos: 3, end_pos: 10 }, '页')).toBe(
      '原文第 2 页 · 第 4–10 字',
    );
    expect(locationLabel({ source: '本人补充', block_no: 0 })).toBe('本人补充');
  });
});
