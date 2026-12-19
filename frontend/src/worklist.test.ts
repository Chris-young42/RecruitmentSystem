import { describe, expect, it } from 'vitest';
import { fieldKinds, recruitmentStages, workItems, type Worklist } from './worklist';

const list: Worklist = {
  total: 9,
  active: 6,
  screening: { count: 2, firstId: 39 },
  scheduling: { count: 1, firstId: 54 },
  verification: { count: 1, firstId: 75 },
  scheduled: 2,
  interviews: [
    {
      applicationId: 88,
      title: '开发工程师',
      company: '测试企业',
      scheduled: '2035-09-11T12:00',
      mode: '线上',
      past: false,
    },
  ],
};
describe('按角色展示，明细沿用投递编号', () => {
  it('企业端待办与最近面试对应具体投递', () => {
    expect(workItems(list, true).map((item) => item.firstId)).toEqual([39, 54, 75, 88]);
  });
  it('求职者只接收自己的补充提醒和面试入口', () => {
    expect(workItems(list, false).map((item) => [item.label, item.count])).toEqual([
      ['累计投递', 9],
      ['进行中', 6],
      ['待补充', 1],
      ['已约面', 2],
    ]);
    expect(workItems({ ...list, interviews: [], scheduled: 0 }, false).at(-1)?.firstId).toBeNull();
  });
  it('进度汇总覆盖全部阶段且不重复计入已结束投递', () => {
    const result = recruitmentStages({
      APPLIED: 31,
      WITHDRAWN: 1,
      REJECTED: 4,
      SCHEDULED: 1,
      HIRED: 3,
    });
    expect(result.total).toBe(40);
    expect(result.items.map((item) => item.count)).toEqual([31, 0, 1, 0, 3, 5]);
    expect(recruitmentStages({}).total).toBe(0);
  });
  it('空简历不产生虚构的字段类别', () => {
    expect(fieldKinds(null)).toEqual([]);
    expect(fieldKinds('技能, 工作, ,项目')).toEqual(['技能', '工作', '项目']);
  });
});
