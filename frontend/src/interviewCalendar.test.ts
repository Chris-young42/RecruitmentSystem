import { describe, it, expect } from 'vitest';
import { calendarEvent } from './interviewCalendar';

const meeting = {
  status: 'SCHEDULED',
  id: 540,
  title: '应用开发工程师',
  company: '示例企业',
  scheduled: '2035-09-11T03:30',
  mode: '技术中心 3 楼',
};
describe('面试日历文件', () => {
  it('北京时间可跨午夜转换，文件不假设面试时长', () => {
    const file = calendarEvent(meeting, false, new Date('2035-01-01T10:00:00Z'));
    expect(file).toContain('DTSTART:20350910T193000Z\r\n');
    expect(file).toContain('DTSTAMP:20350101T100000Z\r\n');
    expect(file).toContain('面试 · 应用开发工程师 · 示例企业');
    expect(file).not.toContain('DTEND');
    expect(file.endsWith('END:VCALENDAR\r\n')).toBe(true);
    expect(calendarEvent(meeting, true)).toContain('候选人 #540');
  });
  it('长中文按字节折行，用户输入不能插入新的日历字段', () => {
    const title = '设计师🚀'.repeat(14);
    const file = calendarEvent({ ...meeting, title, mode: 'A,B;C\\D\r\nATTENDEE:abc' }, false);
    expect(file).not.toContain('\r\nATTENDEE:');
    expect(file).toContain('A\\,B\\;C\\\\D\\nATTENDEE:abc');
    expect(file.split('\r\n').every((l) => new TextEncoder().encode(l).length <= 75)).toBe(true);
    expect(file.replaceAll('\r\n ', '')).toContain(title);
  });
  it('结束、撤回或时间无效时拒绝生成', () => {
    expect(() => calendarEvent({ ...meeting, status: 'WITHDRAWN' }, false)).toThrow();
    expect(() => calendarEvent({ ...meeting, scheduled: '2035-09-11' }, false)).toThrow();
    expect(() => calendarEvent({ ...meeting, scheduled: '2035-15-11T12:23' }, false)).toThrow();
  });
});
