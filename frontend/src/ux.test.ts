import { it, expect, describe } from 'vitest';
import { passwordIssue, fieldError, missingFields } from './ux';
describe('表单与投递提示', () => {
  it('将未分类和缺失技能区分开', () => {
    expect(missingFields(['技能', '项目', '学历'])).toEqual(['工作', '岗位', '薪资']);
    expect(missingFields(['技能', '项目', '工作', '岗位', '薪资'])).toEqual([]);
  });
  it('保存前定位重复、错误或空白的原文引用', () => {
    const blocks = ['开发应用，负责应用维护'];
    expect(fieldError({ block: 1, text: '应用' }, blocks)).toContain('多次');
    expect(fieldError({ block: 1, text: '人工修订' }, blocks)).toContain('不一致');
    expect(fieldError({ block: 1, text: '开发应用' }, blocks)).toBe('');
    expect(fieldError({ block: 0, text: '人工修订' }, blocks)).toBe('');
    expect(fieldError({ block: 0, text: '  ' }, blocks)).toContain('空白');
  });
  it('对密码使用字符数和字节数两种限制', () => {
    expect(passwordIssue('简'.repeat(12), '简'.repeat(12))).toBe('');
    expect(passwordIssue('简'.repeat(25), '')).toContain('72');
    expect(passwordIssue('a'.repeat(12), 'b')).toContain('不一致');
    expect(passwordIssue('a'.repeat(11), '')).toContain('12');
  });
});
