import { describe, it, expect } from 'vitest'
import { money, routeHome, type User } from './api'
describe('工作台入口与金额', () => {
  it('强制初次改密', () =>
    expect(routeHome({ role: 'ADMIN', must_change: true } as User)).toBe('/account'))
  it('管理员配置入口', () => expect(routeHome({ role: 'ADMIN' } as User)).toBe('/admin/models'))
  it('招聘人员入口', () => expect(routeHome({ role: 'EMPLOYER' } as User)).toBe('/employer'))
  it('月薪范围', () => expect(money({ low: 15000, high: 22000 })).toBe('15–22K'))
})
