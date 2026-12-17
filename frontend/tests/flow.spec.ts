import { test, expect, request, type APIRequestContext } from '@playwright/test';
import { readFileSync } from 'node:fs';
import { randomBytes } from 'node:crypto';

const baseURL = 'http://127.0.0.1:18081/api/v1/';
const pass = randomBytes(14).toString('hex');
const prefix = randomBytes(4).toString('hex');
const testpw = () => readFileSync('../.local/test-secrets/admin_password', 'utf8').trim();
async function call(
  ctx: APIRequestContext,
  path: string,
  data?: any,
  method = data ? 'POST' : 'GET',
  expected?: number,
) {
  const headers: Record<string, string> = {};
  if (method !== 'GET') headers['X-CSRF-TOKEN'] = (await (await ctx.get('auth/csrf')).json()).token;
  const r = await ctx.fetch(path, { method, data, headers });
  if (expected !== undefined) {
    expect(r.status(), path).toBe(expected);
    return;
  }
  if (!r.ok()) throw Error(path + ' ' + r.status() + ' ' + (await r.text()).slice(0, 200));
  const text = await r.text();
  return text ? JSON.parse(text) : null;
}
test('注册、修改初始密码、后台密钥、简历、审核、投递、权限和统计', async ({ page }) => {
  const admin = request.newContext({ baseURL }),
    hr = await request.newContext({ baseURL }),
    c = await request.newContext({ baseURL }),
    other = await request.newContext({ baseURL });
  const a = await admin;
  const credentials = { username: 'admin', password: testpw() };
  const profile = await call(a, 'auth/login', credentials).catch(() => {
    credentials.password = testpw().toLowerCase() + 'x';
    return call(a, 'auth/login', credentials);
  });
  if (profile.must_change) {
    const password = testpw().toLowerCase() + 'x';
    await call(a, 'auth/password/change', {
      current: credentials.password,
      password,
      confirm: password,
    });
    credentials.password = password;
    await call(a, 'auth/login', credentials);
  }
  await call(a, 'admin/models');
  for (const provider of ['deepseek', 'bailian'])
    await call(a, 'admin/models/' + provider, undefined, 'DELETE');
  const auth = { password: pass, confirm: pass };
  const user = { ...auth, username: 'candidate' + prefix, role: 'CANDIDATE' };
  const company = { ...auth, username: 'hr' + prefix, role: 'EMPLOYER' };
  const recovery = (await call(c, 'auth/register', user)).recovery;
  await call(c, 'auth/register', { ...user, role: 'ADMIN' }, 'POST', 403);
  await call(c, 'auth/login', user);
  await call(c, 'auth/renew', {});
  await call(c, 'admin/models', undefined, 'GET', 403);
  await call(hr, 'auth/register', company);
  await call(hr, 'auth/login', company);
  await call(hr, 'companies/review-requests', {
    name: '联调测试企业' + prefix,
    description: '自动化验证数据',
  });
  const co = (await call(a, 'admin/reviews')).companies.find((x: any) => x.name.endsWith(prefix));
  await call(a, 'admin/reviews', { id: co.id, kind: 'company', approve: true });
  await call(hr, 'me', undefined, 'GET', 401);
  await call(hr, 'auth/login', company);
  const job = await call(hr, 'jobs', {
    title: '后端工程师',
    category: '后端开发',
    city: '上海',
    low: 15000,
    high: 22000,
    original: '负责订单开发',
    profile: {
      skills: 'Spring Boot，MySQL',
      bonus: '接口自动化',
      projects: '订单开发',
      months: 48,
    },
    weights: [35, 25, 20, 20],
  });
  await call(hr, 'jobs/' + job.id + '/transitions', { status: 'PENDING' });
  await call(a, 'admin/reviews', { id: job.versionId, kind: 'job', approve: true });
  await call(c, 'jobs/' + job.id);
  const headers = { 'X-CSRF-TOKEN': (await (await c.get('auth/csrf')).json()).token };
  const upload = await c.post('resumes', {
    multipart: { title: '开发简历', text: 'Spring Boot 开发订单接口\n张三 13812345678' },
    headers,
  });
  expect(upload.ok()).toBeTruthy();
  const v = await upload.json();
  const rv = await call(c, 'resume-versions/' + v.id + '/confirm', [
    { kind: '技能', text: 'Spring Boot', block: 1 },
    { kind: '工作', text: '2021.01-2023.12', block: 0 },
  ]);
  const body = { jobId: job.id, jobVersion: job.versionId, resumeVersion: rv.id };
  const applied = await call(c, 'applications', body);
  await call(c, 'applications', body, 'POST', 409);
  await call(other, 'auth/register', { ...user, username: 'other' + prefix });
  await call(other, 'auth/login', { ...user, username: 'other' + prefix });
  await call(other, 'matches/' + applied.reportId, undefined, 'GET', 403);
  await call(other, 'resume-versions/' + rv.id, undefined, 'GET', 404);
  await expect.poll(async () => (await call(c, 'tasks/' + applied.taskId)).status).toBe('DONE');
  const report = await call(hr, 'matches/' + applied.reportId);
  expect(report.status).toBe('ERROR');
  expect(report.score).toBe(null);
  expect(report.fields[0].quote).toBe('Spring Boot');
  await call(hr, 'matches/' + applied.reportId + '/evidence/' + report.fields[0].id);
  const path = 'applications/' + applied.applicationId + '/transitions';
  await call(hr, path, { revision: 0, status: 'HIRED' }, 'POST', 409);
  for (const [revision, status] of ['SCREENED', 'SCHEDULED', 'PASSED', 'HIRED'].entries()) {
    await call(hr, path, {
      revision,
      status,
      scheduled: '2035-09-11T12:00',
      mode: '线上',
      note: '记录',
    });
  }
  // Exercise the employer list and evidence panel in an isolated browser context.
  const hrPage = await page
    .context()
    .browser()!
    .newPage({ storageState: await hr.storageState() });
  await hrPage.goto('http://127.0.0.1:18081/employer');
  await hrPage.getByRole('button', { name: /招聘中/ }).click();
  await expect(hrPage.locator('.file-row')).toContainText('后端工程师');
  await hrPage.getByRole('link', { name: '查看投递 · 1' }).click();
  await expect(hrPage).toHaveURL(/candidates\?version=/);
  await hrPage.locator('button[data-app]').first().click();
  await expect(hrPage.locator('.detail')).toContainText('匹配报告');
  await expect(hrPage.getByText('预览 PDF')).toHaveCount(0);
  await hrPage.close();
  const metrics = await call(a, 'admin/funnel?from=2020-01-01&to=2036-01-01&company=' + prefix);
  expect(metrics.c4).toBe(1);
  await call(c, 'auth/password/reset', {
    ...user,
    password: pass + 'x',
    confirm: pass + 'x',
    recovery,
  });
  await call(c, 'auth/password/reset', { ...user, recovery }, 'POST', 400);
  await call(c, 'me', undefined, 'GET', 401);
  await page.goto('/auth');
  await page.getByPlaceholder('4–32 位字母、数字或下划线').fill('admin');
  await page.getByPlaceholder('输入密码').fill(credentials.password);
  await page.getByRole('button', { name: '登录简遇' }).click();
  await expect(page.getByText('DeepSeek Flash')).toBeVisible();
  const key = 'sk-' + randomBytes(20).toString('hex');
  for (const [i, provider] of ['deepseek', 'bailian'].entries()) {
    const form = page.locator('form').nth(i);
    await form.locator('input[type=password]').fill(key);
    if (i) await form.locator('input[type=text],input:not([type])').fill('test-space');
    await form.getByText('保存配置').click();
    await expect(form.locator('.status')).toContainText(key.slice(-4));
    const configs = await call(a, 'admin/models');
    expect(JSON.stringify(configs)).not.toContain(key);
    await form.getByText('清除').click();
    await page.getByText('确认清除').click();
    await expect(form.locator('.status')).toHaveText('未配置');
  }
  await page.getByText('概览').click();
  await expect(page.getByText('处理效率')).toBeVisible();
  await page.goto('/');
  await expect(page.getByText('联调测试企业' + prefix)).toBeVisible();
  await page.getByText('联调测试企业' + prefix).click();
  await expect(page.getByRole('dialog')).toContainText('负责订单开发');
});
test('手机端用户名注册和登录', async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  await page.goto('/auth');
  await page.getByText('注册新账号').click();
  await page
    .locator('form input')
    .nth(0)
    .fill('mobile' + prefix);
  await page.locator('form input').nth(1).fill(pass);
  await page.locator('form input').nth(2).fill(pass);
  await page.getByRole('button', { name: '创建账号' }).click();
  await expect(page.getByText('保存恢复码', { exact: true })).toBeVisible();
  await page.getByText('已保存，前往登录').click();
  await page.getByPlaceholder('输入密码').fill(pass);
  await page.getByRole('button', { name: '登录简遇' }).click();
  await expect(page.getByText('寻找下一份工作')).toBeVisible();
  expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBe(390);
  await page.goto('/resumes');
  await page.getByRole('button', { name: '新建简历' }).click();
  await page.getByPlaceholder('例如：后端开发 · 校招').fill('手机端校对');
  await page.getByPlaceholder('按段落粘贴，每行可单独引用').fill('Spring Boot');
  await page.getByText('继续校对').click();
  await page.getByText('补充字段').click();
  await page.getByPlaceholder('填写内容').fill('Spring Boot');
  await page.getByText('确认并保存').click();
  await expect(page.getByText('手机端校对 · V1')).toBeVisible();
  await page.goto('/');
  await page.getByLabel('岗位关键词').fill('MySQL');
  await page.getByLabel('岗位关键词').press('Enter');
  await expect(page.locator('.applied-filters')).toContainText('MySQL');
  await page.reload();
  await expect(page.getByLabel('岗位关键词')).toHaveValue('MySQL');
  await page.locator('a.job').first().click();
  await expect(page.locator('.share-check')).toContainText('缺少依据的项目不扣分');
  await page.keyboard.press('Escape');
  await expect(page.getByRole('dialog')).toHaveCount(0);
  await expect(page.getByLabel('岗位关键词')).toHaveValue('MySQL');
  await page.locator('a.job').first().click();
  await page.getByRole('link', { name: '校对简历' }).click();
  await expect(page.locator('.field-map')).toContainText('技能');
  await page.getByText('返回岗位').click();
  await expect(page.locator('.share-check')).toBeVisible();
  const link = page.url();
  await page.getByRole('button', { name: '投递岗位' }).click();
  await page.getByRole('button', { name: '确认投递' }).click();
  await expect(page).toHaveURL(/applications/);
  await page.locator('button[data-app]').first().click();
  await expect(page.getByRole('dialog')).toContainText('匹配报告');
  await expect(page.locator('.timeline')).toContainText('流程记录 · 已投递');
  await page.goto(link);
  await expect(page.getByRole('button', { name: '投递岗位' })).toHaveCount(0);
  await page.getByText('查看投递进度').click();
  await expect(page.getByRole('dialog')).toContainText('匹配报告');
});
