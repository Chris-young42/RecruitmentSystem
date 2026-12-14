import { test, expect, request, type APIRequestContext } from '@playwright/test';
import { readFileSync } from 'node:fs';
import { randomBytes } from 'node:crypto';

const baseURL = 'http://127.0.0.1:18081/api/v1/';
const pass = randomBytes(14).toString('hex');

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
async function setupReview(correction = false) {
  const prefix = randomBytes(4).toString('hex');
  const a = await request.newContext({ baseURL });
  const admin = { username: 'admin', password: testpw() };
  const me = await call(a, 'auth/login', admin).catch(() =>
    call(a, 'auth/login', { ...admin, password: admin.password.toLowerCase() + 'x' }),
  );
  if (me.must_change) {
    const password = admin.password.toLowerCase() + 'x';
    await call(a, 'auth/password/change', { current: admin.password, password, confirm: password });
    await call(a, 'auth/login', { username: 'admin', password });
  }
  async function create(role: string, name: string) {
    const ctx = await request.newContext({ baseURL });
    const data = { username: name + prefix, password: pass, confirm: pass, role };
    await call(ctx, 'auth/register', data);
    await call(ctx, 'auth/login', data);
    return { ctx, data };
  }
  const employer = await create('EMPLOYER', 'reviewhr');
  const hr = employer.ctx;
  const candidate = (await create('CANDIDATE', 'reviewcv')).ctx;
  await call(hr, 'companies/review-requests', { name: '核实测试' + prefix, description: '测试资料' });
  const company = (await call(a, 'admin/reviews')).companies.find((v: any) => v.name.endsWith(prefix));
  await call(a, 'admin/reviews', { id: company.id, kind: 'company', approve: true });
  await call(hr, 'me', undefined, 'GET', 401);
  await call(hr, 'auth/login', employer.data);
  const job = await call(hr, 'jobs', {
    title: '应用工程师',
    category: '应用开发',
    city: '杭州',
    low: 12000,
    high: 20000,
    original: '要求本科及以上，掌握缓存技术',
    profile: {
      skillsRequired: true,
      skills: 'Redis',
      ...(correction ? { bonus: 'Java', projects: '订单开发' } : {}),
      degree: correction ? '' : '本科',
      months: correction ? 12 : 0,
    },
    weights: correction ? [35, 25, 20, 20] : [0, 0, 0, 100],
  });
  await call(hr, 'jobs/' + job.id + '/transitions', { status: 'PENDING' });
  await call(a, 'admin/reviews', { id: job.versionId, kind: 'job', approve: true });
  const cv = await candidate.post('resumes', {
    multipart: { title: '应用开发简历', text: correction ? 'Redis\n应用工程师' : '应用开发' },
    headers: { 'X-CSRF-TOKEN': (await call(candidate, 'auth/csrf')).token },
  });
  const version = await call(
    candidate,
    'resume-versions/' + (await cv.json()).id + '/confirm',
    correction
      ? [{ kind: '工作', text: 'Redis', block: 1 }]
      : [
          { kind: '岗位', text: '应用开发', block: 1 },
          { kind: '薪资', text: '15000-18000', block: 0 },
        ],
  );
  const result = await call(candidate, 'applications', {
    jobId: job.id,
    jobVersion: job.versionId,
    resumeVersion: version.id,
  });
  await expect.poll(async () => (await call(candidate, 'tasks/' + result.taskId)).status).toBe('DONE');
  const report = await call(hr, 'matches/' + result.reportId);
  expect(report.status).toBe(correction ? 'SCORED' : 'VERIFY');
  return { hr, candidate, report, id: result.applicationId, create };
}

test('企业逐项核实、手机端补充、重算、纠错、归档与权限隔离', async ({ browser }) => {
  test.setTimeout(110000);
  const { hr, candidate, report, id, create } = await setupReview();
  const path = 'applications/' + id + '/verification';
  const other = (await create('CANDIDATE', 'unrelated')).ctx;
  const anotherCompany = (await create('EMPLOYER', 'otherhr')).ctx;
  async function send(
    ctx: APIRequestContext,
    action: string,
    code = 200,
    extra: Record<string, any> = {},
  ) {
    const res = await ctx.post(path, {
      multipart: {
        action,
        reportId: report.id,
        previousId: 0,
        item: 'J1',
        note: '记录具体依据',
        ...extra,
      },
      headers: { 'X-CSRF-TOKEN': (await call(ctx, 'auth/csrf')).token },
    });
    expect(res.status(), action + ' expected ' + code).toBe(code);
    return res;
  }
  await send(other, 'REPLY', 403);
  await send(anotherCompany, 'PASS', 403);
  await send(candidate, 'PASS', 403);
  await send(candidate, 'REPLY', 409);
  await send(hr, 'PASS', 400, { item: 'J17' });
  await send(hr, 'REQUEST', 400, { note: '请说明婚育情况' });
  const company = await browser.newPage({
    storageState: await hr.storageState(),
    viewport: { width: 1440, height: 940 },
  });
  const seeker = await browser.newPage({
    storageState: await candidate.storageState(),
    viewport: { width: 390, height: 844 },
  });
  const site = 'http://127.0.0.1:18081';
  await company.goto(site + '/candidates');
  await company.getByRole('button', { name: /待核实 1/ }).click();
  await company.locator('button[data-app]').click();
  const item = company.locator('[data-review=J1]');
  const second = company.locator('[data-review=J2]');
  const dialogue = company.getByRole('dialog');
  const decide = async (which: typeof item, label: string, note: string) => {
    await which.getByRole('button', { name: label, exact: true }).click();
    await dialogue.locator('textarea').fill(note);
    await dialogue
      .getByRole('button', { name: label === '请求补充' ? '发送请求' : label, exact: true })
      .click();
    await expect(dialogue).toHaveCount(0);
  };
  await decide(item, '请求补充', '请提供缓存项目中使用 Redis 的职责和依据。');
  await expect(item).toContainText('等待补充');
  expect(await call(candidate, 'applications/verification-count')).toBe(1);
  expect(await call(other, 'applications/verification-count')).toBe(0);
  await send(hr, 'REQUEST', 409);
  const requestId = (await call(candidate, 'matches/' + report.id)).verification[0].id;
  await send(candidate, 'REPLY', 400, {
    previousId: requestId,
    file: { name: 'fake.pdf', mimeType: 'application/pdf', buffer: Buffer.from('badfile.txt') },
    share: true,
  });
  await seeker.goto(site + '/');
  await expect(seeker.locator('.navtoggle .inbox-count')).toHaveText('1');
  await seeker.goto(site + '/applications');
  await seeker.getByRole('button', { name: /去补充/ }).click();
  await expect(seeker.getByText('待我补充', { exact: true })).toBeVisible();
  await seeker.getByRole('button', { name: '补充材料', exact: true }).click();
  const editor = seeker.getByRole('dialog').last();
  await editor.locator('textarea').fill('实现 Redis 订单缓存，联系方式 13812345678');
  const sample = await browser.newPage();
  await sample.setContent('<h1>Redis</h1><p>Project documentation</p>');
  const buffer = await sample.pdf({ format: 'A4' });
  await sample.close();
  await editor
    .locator('input[type=file]')
    .setInputFiles({ name: 'proof.pdf', mimeType: 'application/pdf', buffer });
  const submit = editor.getByRole('button', { name: '提交补充', exact: true });
  await expect(submit).toBeDisabled();
  await editor.getByRole('checkbox').check();
  await submit.click();
  await expect(seeker.locator('[data-review=J1]')).toContainText('已提交 · 待核实');
  expect(await seeker.evaluate(() => document.documentElement.scrollWidth)).toBe(390);
  await send(candidate, 'REPLY', 409, { previousId: requestId });
  expect(await call(hr, 'applications/verification-count')).toBe(1);
  expect(await call(candidate, 'applications/verification-count')).toBe(0);
  const info = await call(hr, 'matches/' + report.id);
  const proof = path + '/' + info.verification[1].id + '/file';
  expect(info.verification[1].note).not.toContain('13812345678');
  expect((await other.get(proof)).status()).toBe(403);
  expect((await anotherCompany.get(proof)).status()).toBe(403);
  expect((await hr.get(proof)).headers()['cache-control']).toContain('no-store');
  expect((await (await candidate.get(proof)).body()).equals(buffer)).toBeTruthy();
  await company.getByRole('button', { name: '刷新', exact: true }).click();
  await expect(item).toContainText('已补充 · 待复核');
  await item.getByRole('button', { name: '查看证明材料' }).click();
  await expect(dialogue.locator('canvas')).toBeVisible();
  await company.keyboard.press('Escape');
  await decide(item, '确认符合', '已核对项目证明和本人职责');
  await expect(item).toContainText('已确认符合', { timeout: 12000 });
  await expect(company.locator('.score')).toContainText('待核实');
  expect(await call(hr, 'applications/verification-count')).toBe(0);
  await send(hr, 'FAIL', 409);
  await decide(second, '请求补充', '请提供学历相关证明，并遮盖个人信息');
  const current = (await call(candidate, 'applications'))[0];
  const interim = await call(candidate, 'matches/' + current.report_id);
  const image = await seeker.screenshot({ type: 'png' });
  const options = {
    reportId: interim.id,
    item: 'J2',
    previousId: interim.verification.at(-1).id,
    share: true,
    file: { name: 'proof.png', mimeType: 'image/png', buffer: image },
  };
  await send(candidate, 'REPLY', 400, { ...options, share: false });
  await send(candidate, 'REPLY', 200, options);
  await company.getByRole('button', { name: '刷新', exact: true }).click();
  await expect(second).toContainText('已补充 · 待复核');
  await second.getByRole('button', { name: '查看证明材料' }).click();
  await expect(dialogue.locator('img')).toBeVisible();
  await company.keyboard.press('Escape');
  await decide(second, '确认不符合', '学历情况仍未达到要求');
  await expect(company.locator('.score')).toContainText('条件冲突', { timeout: 12000 });
  const app = async () => (await call(candidate, 'applications'))[0];
  expect((await app()).status).toBe('APPLIED');
  expect((await app()).score).toBeNull();
  await decide(second, '重新核实', '更正上次核实，重新查看学历凭证');
  await expect(second).toContainText('请求补充', { timeout: 12000 });
  await decide(second, '确认符合', '已核对本科毕业证明');
  await expect(company.locator('.score')).toContainText('100 分', { timeout: 12000 });
  expect((await app()).matchStatus).toBe('SCORED');
  expect((await call(hr, 'matches/' + report.id)).status).toBe('VERIFY');
  await company.getByText(/历史报告 ·/).click();
  await company.locator('details[open] button.line').first().click();
  await expect(dialogue.locator('.score')).toContainText('待核实');
  await expect(dialogue.locator('[data-review]')).toHaveCount(0);
  await company.keyboard.press('Escape');
  const retry = await call(candidate, 'applications/' + id + '/rematch', {});
  await expect.poll(async () => (await call(candidate, 'tasks/' + retry.taskId)).status).toBe('DONE');
  const latest = await app();
  expect(latest.score).toBe(100);
  expect(latest.resume_version).toBe(report.resume_version);
  const record = await call(candidate, 'matches/' + latest.report_id);
  expect(record.verification).toHaveLength(8);
  expect(record.verification.every((e: any) => !e.actor)).toBeTruthy();
  await call(candidate, 'applications/' + id + '/transitions', { status: 'WITHDRAWN', revision: 0 });
  await send(hr, 'REOPEN', 409, { reportId: latest.report_id, previousId: record.verification[2].id });
  await company.close();
  await seeker.close();
});

test('补全已投递简历，原报告可回看，后续重算使用补全版本', async ({ browser }) => {
  const { candidate, hr, report, id, create } = await setupReview(true);
  expect(report.score).toBe(0);
  const path = 'applications/' + id + '/supplement';
  const other = (await create('CANDIDATE', 'wronguser')).ctx;
  await call(other, path, { reportId: report.id }, 'POST', 403);
  await call(hr, path, { reportId: report.id }, 'POST', 403);
  await call(
    candidate,
    path,
    { reportId: report.id, fields: [{ kind: '项目', text: '不存在的引用', block: 1 }] },
    'POST',
    400,
  );
  const p = await browser.newPage({
    storageState: await candidate.storageState(),
    viewport: { width: 1366, height: 900 },
  });
  await p.goto('http://127.0.0.1:18081/applications');
  await p.locator('[data-app]').first().click();
  await expect(p.locator('.explanation')).toContainText('缺少岗位、薪资');
  await p.getByText('补全资料并重新匹配').click();
  await p.getByText('引用此段').last().click();
  const modal = p.getByRole('dialog');
  await modal.locator('select').selectOption({ label: '岗位' });
  await modal.getByText('添加引用').click();
  await p.getByRole('button', { name: '薪资', exact: true }).click();
  await p.locator('.field-list textarea').last().fill('15-20K');
  for (const [kind, value] of [
    ['技能', 'Java'],
    ['项目', '订单开发'],
    ['工作', '2022.01–2022.12 负责订单开发'],
  ]) {
    if (kind === '工作') {
      await p.getByRole('button', { name: '补充字段', exact: true }).click();
      await p
        .locator('.field-list .box')
        .last()
        .locator('select')
        .first()
        .selectOption({ label: '工作' });
    } else await p.getByRole('button', { name: kind, exact: true }).click();
    await p.locator('.field-list textarea').last().fill(value);
  }
  await p.getByText('核对并提交新版本').click();
  await modal.getByText('提交并重新匹配').click();
  await expect(p.locator('.score')).toContainText('100 分', { timeout: 14000 });
  const updated = (await call(candidate, 'applications'))[0];
  expect(updated.resume_version).toBe(report.resume_version);
  expect(updated.report_id).not.toBe(report.id);
  expect((await call(hr, 'matches/' + report.id)).score).toBe(0);
  await call(candidate, path, { reportId: report.id }, 'POST', 409);
  await p.locator('[data-item=J1] button.open-ref').click();
  await p.locator('[data-item=J5] button.open-ref').click();
  await expect(p.locator('.evidence-quote')).toHaveCount(2);
  await expect(p.locator('[data-item=J5]')).toContainText('原文第 2 段');
  await p.setViewportSize({ width: 375, height: 844 });
  await expect(p.locator('[data-item=J5]')).toContainText('应用工程师');
  expect(await p.locator('.report').evaluate((el) => el.scrollWidth - el.clientWidth)).toBeLessThan(2);
  const phone = await browser.newPage({
    storageState: await hr.storageState(),
    viewport: { width: 390, height: 844 },
  });
  await phone.goto('http://127.0.0.1:18081/candidates');
  await phone.locator('[data-app]').first().click();
  const last = phone.locator('[data-item=J6]');
  await last.locator('button.open-ref').click();
  await last.locator('blockquote').scrollIntoViewIfNeeded();
  await expect(last.locator('blockquote')).toBeInViewport();
  expect(
    await phone
      .locator('.detail')
      .evaluate(
        (e) => e.clientHeight <= innerHeight && e.scrollTop > 0 && e.scrollWidth <= e.clientWidth,
      ),
  ).toBe(true);
  await phone.close();
  const retry = await call(hr, 'applications/' + id + '/rematch', {});
  await expect.poll(async () => (await call(hr, 'tasks/' + retry.taskId)).status).toBe('DONE');
  const latest = await call(hr, 'matches/' + retry.reportId);
  expect(latest.details.scores).toEqual([1, 1, 1, 1]);
  expect(latest.resume_version).not.toBe(report.resume_version);
  expect(latest.score).toBe(100);
  await p.close();
});
