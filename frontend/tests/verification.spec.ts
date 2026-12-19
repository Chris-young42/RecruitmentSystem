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
async function loginAdmin() {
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
  return a;
}
async function setupReview(correction = false) {
  const prefix = randomBytes(4).toString('hex');
  const a = await loginAdmin();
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
  await call(hr, 'companies/review-requests', {
    name: '核实测试' + prefix,
    description: '测试资料',
  });
  const company = (await call(a, 'admin/reviews')).companies.find((v: any) =>
    v.name.endsWith(prefix),
  );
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
      skills: correction ? 'Kubernetes' : 'Redis',
      ...(correction ? { bonus: 'Spring Boot', projects: '订单开发' } : {}),
      degree: correction ? '' : '本科',
      months: correction ? 12 : 0,
    },
    weights: correction ? [35, 25, 20, 20] : [0, 0, 0, 100],
  });
  await call(hr, 'jobs/' + job.id + '/transitions', { status: 'PENDING' });
  await call(a, 'admin/reviews', { id: job.versionId, kind: 'job', approve: true });
  const cv = await candidate.post('resumes', {
    multipart: {
      title: '应用开发简历',
      text: correction
        ? '一期负责 K8s 部署，未使用 Spring Boot\n应用工程师\n二期使用 SpringBoot3 开发接口'
        : '应用开发',
    },
    headers: { 'X-CSRF-TOKEN': (await call(candidate, 'auth/csrf')).token },
  });
  const version = await call(
    candidate,
    'resume-versions/' + (await cv.json()).id + '/confirm',
    correction
      ? [{ kind: '工作', text: '一期负责 K8s 部署，未使用 Spring Boot', block: 1 }]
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
  await expect
    .poll(async () => (await call(candidate, 'tasks/' + result.taskId)).status)
    .toBe('DONE');
  const report = await call(hr, 'matches/' + result.reportId);
  expect(report.status).toBe(correction ? 'ERROR' : 'VERIFY');
  return { admin: a, hr, candidate, report, id: result.applicationId, create };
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
  await expect(company.locator('.score')).toContainText('计算异常', { timeout: 12000 });
  expect((await app()).matchStatus).toBe('ERROR');
  expect((await call(hr, 'matches/' + report.id)).status).toBe('VERIFY');
  await company.getByText(/历史报告 ·/).click();
  await company.locator('details[open] button.line').first().click();
  await expect(dialogue.locator('.score')).toContainText('待核实');
  await expect(dialogue.locator('[data-review]')).toHaveCount(0);
  await company.keyboard.press('Escape');
  const retry = await call(candidate, 'applications/' + id + '/rematch', {});
  await expect
    .poll(async () => (await call(candidate, 'tasks/' + retry.taskId)).status)
    .toBe('DONE');
  const latest = await app();
  expect(latest.score).toBeNull();
  expect(latest.resume_version).toBe(report.resume_version);
  const record = await call(candidate, 'matches/' + latest.report_id);
  expect(record.verification).toHaveLength(8);
  expect(record.verification.every((e: any) => !e.actor)).toBeTruthy();
  await call(candidate, 'applications/' + id + '/transitions', {
    status: 'WITHDRAWN',
    revision: 0,
  });
  await send(hr, 'REOPEN', 409, {
    reportId: latest.report_id,
    previousId: record.verification[2].id,
  });
  await company.close();
  await seeker.close();
});

test('补全已投递简历，原报告可回看，后续重算使用补全版本', async ({ browser }) => {
  const { candidate, hr, report, id, create } = await setupReview(true);
  expect(report.score).toBeNull();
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
  await expect(p.locator('.report')).toContainText('未配置 DeepSeek');
  await expect(p.locator('.assessment')).toHaveCount(0);
  await p.getByText('补全资料并重新匹配').click();
  await expect(p.locator('.skill-hints')).toContainText('SpringBoot3');
  await p.getByText('核对并引用').click();
  await p.getByRole('dialog').locator('select').selectOption({ label: '工作' });
  await p.getByText('添加引用').click();
  await p.getByText('引用此段').nth(1).click();
  const modal = p.getByRole('dialog');
  await modal.locator('select').selectOption({ label: '岗位' });
  await modal.getByText('添加引用').click();
  await p.getByRole('button', { name: '薪资', exact: true }).click();
  await p.locator('.field-list textarea').last().fill('15-20K');
  for (const [kind, value] of [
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
  await expect(p.locator('.score')).toContainText('计算异常', { timeout: 14000 });
  const updated = (await call(candidate, 'applications'))[0];
  expect(updated.resume_version).toBe(report.resume_version);
  expect(updated.report_id).not.toBe(report.id);
  expect((await call(hr, 'matches/' + report.id)).score).toBeNull();
  await call(candidate, path, { reportId: report.id }, 'POST', 409);
  await p.locator('[data-item=J1] button.open-ref').click();
  await expect(p.locator('.evidence-quote')).toHaveCount(1);
  await expect(p.locator('[data-item=J1]')).toContainText('原文第 1 段');
  await call(candidate, 'matches/' + updated.report_id + '/assessment', {}, 'POST', 403);
  await call(hr, 'matches/' + updated.report_id + '/assessment', {}, 'POST', 400);
  const detail = await call(hr, 'matches/' + updated.report_id);
  expect(
    detail.fields.some((f: any) => f.field_name === '工作' && f.quote.includes('SpringBoot3')),
  ).toBeTruthy();
  expect(detail.details.scoring).toContain('deepseek-flash');
  await p.setViewportSize({ width: 375, height: 844 });
  await expect(p.locator('[data-item=J1]')).toContainText('K8s');
  expect(await p.locator('.report').evaluate((el) => el.scrollWidth - el.clientWidth)).toBeLessThan(
    2,
  );
  const phone = await browser.newPage({
    storageState: await hr.storageState(),
    viewport: { width: 390, height: 844 },
  });
  // Render a cited AI response without requiring a paid API key.
  const cite = detail.fields.find((f: any) => f.field_name === '薪资').id;
  const point = { text: '求职者提供了期望月薪区间，面试时可进一步确认。', evidence: [cite] };
  await phone.route('**/matches/' + updated.report_id, (route) => {
    const details = structuredClone(detail.details);
    Object.assign(details, { scores: [0.8, 0.72, 0.7, 0.9], warning: undefined });
    Object.assign(details.items[5], {
      value: 0.9,
      judgment: '充分匹配',
      reason: '月薪区间重合',
      evidence: [cite],
    });
    return route.fulfill({ json: { ...detail, details, score: 78, status: 'SCORED' } });
  });
  await phone.route('**/matches/' + updated.report_id + '/assessment', (route) =>
    route.fulfill({ json: { taskId: 999998 } }),
  );
  await phone.route('**/tasks/999998', (route) =>
    route.fulfill({
      json: {
        status: 'DONE',
        result: { overview: point, strengths: [], gaps: [], questions: [point] },
      },
    }),
  );
  await phone.goto('http://127.0.0.1:18081/candidates');
  await phone.locator('[data-app]').first().click();
  await phone.getByText('生成简历评价').click();
  await expect(phone.locator('.assessment')).toContainText('期望月薪区间');
  await phone.locator('.assessment summary').first().click();
  await expect(phone.locator('.assessment blockquote').first()).toContainText('15-20K');
  const last = phone.locator('[data-item=J6]');
  await expect(last).toContainText('月薪区间重合');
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
  for (const scenario of ['partial', 'missing', 'legacy']) {
    await phone.route('**/matches/' + updated.report_id, (route) => {
      const details = structuredClone(detail.details);
      const partial = scenario === 'partial';
      const legacy = scenario === 'legacy';
      const blank = legacy ? 0 : null;
      Object.assign(details, {
        warning: undefined,
        scores: [blank, blank, blank, partial ? 0.9 : blank],
        referenceScore: partial ? 90 : undefined,
        ratedCount: partial ? 1 : 0,
        criteriaCount: 5,
      });
      for (const row of details.items.slice(1)) {
        Object.assign(row, {
          value: blank,
          judgment: legacy ? '证据不足' : '待补充',
          reason: '请补充相关经历',
        });
      }
      if (partial)
        Object.assign(details.items[5], {
          value: 0.9,
          judgment: '充分匹配',
          reason: '区间重合',
          evidence: [cite],
        });
      return route.fulfill({
        json: { ...detail, details, score: blank, status: legacy ? 'LEGACY' : 'PARTIAL' },
      });
    });
    await phone.reload();
    await phone.locator('[data-app]').first().click();
    await expect(phone.locator('.score')).toContainText(
      scenario === 'legacy' ? '待重评' : '待补充或核对',
    );
    await expect(phone.locator('.report [role=meter]')).toHaveCount(scenario === 'partial' ? 1 : 0);
    await expect(phone.locator('.summary-block')).toContainText(
      scenario === 'partial' ? '参考分 90' : scenario === 'legacy' ? '待重评' : '暂无可评分的要求',
    );
    await expect(phone.locator('.report')).not.toContainText(
      /(?:^|\D)0(?:\.00)?\s*(?:分|\/\s*100)/,
    );
    await expect(phone.locator('[data-item=J2]')).toContainText(
      scenario === 'legacy' ? '待重评' : '暂不计分',
    );
  }
  await phone.close();
  const retry = await call(hr, 'applications/' + id + '/rematch', {});
  await expect.poll(async () => (await call(hr, 'tasks/' + retry.taskId)).status).toBe('DONE');
  const latest = await call(hr, 'matches/' + retry.reportId);
  expect(latest.details.scores).toBeUndefined();
  expect(latest.details.items[0].matchedTerm).toBe('K8s');
  expect(latest.details.items[1].judgment).toBe('待计算');
  await call(hr, 'matches/' + report.id + '/skill-suggestions', undefined, 'GET', 403);
  await call(other, 'matches/' + report.id + '/skill-suggestions', undefined, 'GET', 403);
  expect(latest.resume_version).not.toBe(report.resume_version);
  expect(latest.score).toBeNull();
  await p.close();
});

test('跨页筛选、岗位排序、审核与待办定位', async ({ browser }) => {
  test.setTimeout(110000);
  const { hr, candidate, admin, id, report } = await setupReview();
  const tag = '分页' + randomBytes(3).toString('hex');
  const jobs = [];
  for (let i = 0; i < 11; i++) {
    const job = await call(hr, 'jobs', {
      title: tag + '岗位' + i,
      category: '开发',
      city: '杭州',
      low: 10000,
      high: 20000 + i,
      original: '负责服务开发',
      profile: { skills: '后端', months: 0 },
      weights: [100, 0, 0, 0],
    });
    jobs.push(job);
    await call(hr, 'jobs/' + job.id + '/transitions', { status: 'PENDING' });
  }
  const queue = await call(admin, 'admin/reviews?page=1&size=5');
  expect(queue.total).toBeGreaterThanOrEqual(11);
  expect(queue.items).toHaveLength(5);
  expect(queue.items[0].profile.skills).toBe('后端');
  const last = await call(hr, 'employer/jobs?page=99&size=5&state=PENDING');
  expect(last.page).toBe(3);
  expect(last.items).toHaveLength(1);
  expect(last.counts.OPEN).toBe(1);
  const p = await browser.newPage({
    storageState: await hr.storageState(),
    viewport: { width: 1440, height: 940 },
  });
  await p.goto('http://127.0.0.1:18081/employer');
  await expect(p.locator('.file-row')).toHaveCount(10);
  await p.getByRole('button', { name: '下一页' }).click();
  await expect(p.locator('.file-row')).toHaveCount(2);
  await p.getByRole('button', { name: /招聘中/ }).click();
  await expect(p.locator('.file-row')).toHaveCount(1);
  await p.getByRole('button', { name: /全部/ }).click();
  await p.setViewportSize({ width: 375, height: 844 });
  await p.getByLabel('每页条数').selectOption('5');
  await expect(p.locator('.file-row')).toHaveCount(5);
  await p.getByLabel('跳转页码').fill('3');
  await p.getByLabel('跳转页码').press('Enter');
  await expect(p.locator('.file-row')).toHaveCount(2);
  expect(await p.locator('.pager').evaluate((e) => e.scrollWidth - e.clientWidth)).toBeLessThan(2);
  await p.close();
  for (const job of jobs) {
    await call(admin, 'admin/reviews', { id: job.versionId, kind: 'job', approve: true });
    await call(candidate, 'applications', {
      jobId: job.id,
      jobVersion: job.versionId,
      resumeVersion: report.resume_version,
    });
  }
  const sorted = await call(candidate, 'jobs?sort=pay&page=2&size=5&q=' + encodeURIComponent(tag));
  expect(sorted.total).toBe(11);
  expect(sorted.items.map((j: any) => j.high)).toEqual([20005, 20004, 20003, 20002, 20001]);
  const focused = await call(candidate, 'applications?focus=' + id + '&page=1&size=5');
  expect(focused.page).toBe(3);
  expect(focused.items.at(-1).id).toBe(id);
  await expect
    .poll(async () => {
      const page = await call(candidate, 'applications?page=1&size=20');
      return page.items.filter((item: any) => item.matchStatus === 'WAITING').length;
    })
    .toBe(0);

  const user = await browser.newPage({
    storageState: await candidate.storageState(),
    viewport: { width: 390, height: 844 },
  });
  await user.goto('http://127.0.0.1:18081/applications?show=' + id);
  await expect(user.getByRole('dialog')).toContainText('待核实');
  await user.close();
  const audit = await call(admin, 'admin/audits?page=1&size=5&q=' + encodeURIComponent('审核'));
  expect(audit.total).toBeGreaterThanOrEqual(11);
  expect(audit.items.length).toBe(5);
  await call(candidate, 'admin/audits?page=1&size=5', undefined, 'GET', 403);
  await call(candidate, 'jobs?page=1&size=101', undefined, 'GET', 400);
  await call(candidate, 'resumes?page=0', undefined, 'GET', 400);
});

test('收藏按账号隔离、暂停自动隐藏、简历自查直接定位', async ({ browser }) => {
  const { hr, candidate, create, admin } = await setupReview();
  const job = (await call(hr, 'employer/jobs'))[0];
  const other = (await create('CANDIDATE', 'othercv')).ctx;
  const url = 'jobs/' + job.id + '/bookmark';
  const saved = 'jobs?savedOnly=true&page=1&size=5';
  await call(hr, url, undefined, 'PUT', 403);
  await call(admin, saved, undefined, 'GET', 403);
  await call(candidate, url, undefined, 'PUT', 204);
  await call(candidate, url, undefined, 'PUT', 204);
  expect((await call(candidate, saved)).total).toBe(1);
  expect((await call(other, saved)).extra.savedCount).toBe(0);
  expect((await call(other, 'jobs/' + job.id)).saved).toBe(false);
  await call(hr, 'jobs/' + job.id + '/transitions', { status: 'PAUSED' });
  expect((await call(candidate, saved)).total).toBe(0);
  await call(candidate, url, undefined, 'PUT', 404);
  await call(hr, 'jobs/' + job.id + '/transitions', { status: 'OPEN' });
  const p = await browser.newPage({
    storageState: await candidate.storageState(),
    viewport: { width: 375, height: 844 },
  });
  await p.goto('http://127.0.0.1:18081/');
  await p.getByRole('button', { name: /我的收藏/ }).click();
  await expect(p.locator('.job-entry')).toHaveCount(1);
  await expect(p.locator('.job-entry')).toContainText('已投递');
  await p.getByRole('button', { name: /取消收藏/ }).click();
  await expect(p.locator('.empty')).toContainText('暂无在招的收藏岗位');
  expect((await call(candidate, saved)).total).toBe(0);
  await p.getByRole('button', { name: '浏览在招岗位' }).click();
  await expect(p.locator('.job-entry').first()).toBeVisible();
  await p.goto('http://127.0.0.1:18081/resumes');
  await p.getByRole('button', { name: '查看岗位', exact: true }).click();
  await expect(p.locator('.field-list textarea').first()).toBeFocused();
  await p.getByRole('button', { name: '返回我的简历' }).click();
  await p.getByRole('button', { name: '补充项目', exact: true }).click();
  await expect(p.locator('.field-list textarea').last()).toBeFocused();
  await expect(p.locator('.field-list .box').last().locator('select').first()).toHaveValue('项目');
  await p.close();
});

test('招聘待办、按招聘进度与匹配结果组合筛选、面试日程及审核记录', async ({ browser }) => {
  const { admin, hr, candidate, id, create } = await setupReview();
  const other = (await create('EMPLOYER', 'hrisolation')).ctx;
  const summary = await call(hr, 'workspace');
  expect(summary.screening).toMatchObject({ count: 1, firstId: id });
  expect((await call(other, 'workspace')).total).toBe(0);
  await call(admin, 'workspace', undefined, 'GET', 403);
  const p = await browser.newPage({ storageState: await hr.storageState() });
  await p.goto('http://127.0.0.1:18081/employer');
  await p.locator('.work-item.screening').click();
  await expect(p.locator('.candidate-title')).toContainText('#' + id);
  await p.locator('.candidate-title').getByRole('button', { name: '关闭' }).click();
  await p
    .locator('.board-stages')
    .getByRole('button', { name: /待初筛/ })
    .click();
  await expect(p.getByRole('combobox', { name: '招聘进度', exact: true })).toHaveValue('APPLIED');
  await p
    .locator('.candidate-tools')
    .getByRole('button', { name: /待核实/ })
    .click();
  await expect(p.locator('[data-app]')).toHaveCount(1);
  await p.getByRole('combobox', { name: '招聘进度', exact: true }).selectOption('SCHEDULED');
  await expect(p.locator('.app-list')).toContainText('暂无符合条件');
  await p.locator('.app-list').getByRole('button', { name: '查看全部' }).click();
  await expect(p.locator('[data-app]')).toHaveCount(1);
  const path = 'applications/' + id + '/transitions';
  await call(hr, path, { status: 'SCREENED' }, 'POST', 400);
  await call(hr, path, { revision: 0, status: 'SCREENED' });
  await call(hr, path, {
    revision: 1,
    status: 'SCHEDULED',
    mode: '线上',
    scheduled: '2035-09-11T12:00',
  });
  const candidateEntry = (await call(candidate, 'applications?page=1')).items[0];
  expect(candidateEntry.matchingResume).toBeTruthy();
  expect(candidateEntry.matchingVersion).toBeGreaterThan(0);
  const employerEntry = (await call(hr, 'applications?page=1')).items[0];
  expect(employerEntry).not.toHaveProperty('matchingResume');
  expect(employerEntry).not.toHaveProperty('candidate_id');
  const work = await call(candidate, 'workspace');
  expect(work.interviews[0]).toMatchObject({
    applicationId: id,
    scheduled: '2035-09-11T12:00',
    past: false,
  });
  expect((await call(other, 'workspace')).interviews).toHaveLength(0);
  const cv = await browser.newPage({
    storageState: await candidate.storageState(),
    viewport: { width: 360, height: 800 },
  });
  await cv.goto('http://127.0.0.1:18081/');
  await cv.locator('.work-date').click();
  await expect(cv.getByRole('dialog')).toContainText('2035-09-11 12:00');
  const readyFile = cv.waitForEvent('download');
  await cv.getByRole('button', { name: '下载日历文件' }).click();
  const file = await readyFile;
  expect(file.suggestedFilename()).toBe('interview-' + id + '.ics');
  expect(readFileSync(await file.path(), 'utf8')).toContain('DTSTART:20350911T040000Z');
  await call(hr, path, { revision: 2, status: 'PASSED', note: '面试结束' });
  expect((await call(candidate, 'workspace')).interviews).toHaveLength(0);
  const audit = 'admin/review-history?kind=job&page=1&size=5';
  await call(hr, audit, undefined, 'GET', 403);
  const decisions = await call(admin, audit);
  expect(decisions.total).toBe(decisions.counts.job);
  expect(decisions.items.every((r: any) => r.kind === 'job')).toBeTruthy();
  const a = await browser.newPage({ storageState: await admin.storageState() });
  await a.goto('http://127.0.0.1:18081/admin/reviews');
  await a.getByRole('button', { name: '审核记录', exact: true }).click();
  await a.getByRole('button', { name: /岗位发布/ }).click();
  await expect(a.locator('.history-entry').first()).toContainText('岗位发布');
  await a.goto('http://127.0.0.1:18081/admin/rules');
  await expect(a.locator('.example-total output')).toHaveText('83.50');
  await a.getByLabel('技能语义示例得分').press('ArrowLeft');
  await expect(a.locator('.example-total output')).toHaveText('83.15');
  await Promise.all([p.close(), a.close(), cv.close()]);
});

test('账户动态限本人查看，换发时退出当前设备且只显示一次新码', async ({ browser }) => {
  const suffix = randomBytes(5).toString('hex');
  const [cv, other] = await Promise.all([
    request.newContext({ baseURL }),
    request.newContext({ baseURL }),
  ]);
  await call(cv, 'me/activity', undefined, 'GET', 401);
  const credentials = { username: 'me' + suffix, password: pass, confirm: pass, role: 'CANDIDATE' };
  const initial = await call(cv, 'auth/register', credentials);
  await call(cv, 'auth/login', credentials);
  const otherUser = { ...credentials, username: 'other' + suffix };
  await call(other, 'auth/register', otherUser);
  await call(other, 'auth/login', otherUser);
  const p = await browser.newPage({
    storageState: await cv.storageState(),
    viewport: { width: 360, height: 800 },
  });
  await p.goto('http://127.0.0.1:18081/account');
  await expect(p.locator('.activity-card li')).toHaveCount(1);
  await expect(p.locator('.activity-card li')).toContainText('登录');
  await p.getByRole('button', { name: '换发恢复码', exact: true }).click();
  await p.getByLabel('当前密码').fill(pass);
  await p.locator('form button:not([type=button])').last().click();
  await expect(p.getByText('保存恢复码', { exact: true })).toBeVisible();
  const next = await p.locator('code').innerText();
  expect(next.length).toBeGreaterThan(16);
  expect(next === initial.recovery).toBe(false);
  await call(cv, 'me', undefined, 'GET', 401);
  await call(
    cv,
    'auth/password/reset',
    { ...credentials, recovery: initial.recovery },
    'POST',
    400,
  );
  const fresh = await call(cv, 'auth/password/reset', {
    ...credentials,
    recovery: next,
    password: pass + 'a',
    confirm: pass + 'a',
  });
  expect(Boolean(fresh.recovery)).toBe(true);
  await call(cv, 'auth/login', { ...credentials, password: pass + 'a' });
  const recent = await call(cv, 'me/activity');
  expect(recent.map((event: any) => event.action)).toEqual([
    '登录',
    '重置密码',
    '换发恢复码',
    '登录',
  ]);
  expect(
    recent.every(
      (event: any) =>
        Object.keys(event).sort().join(',') === 'action,occurredAt' &&
        Number.isFinite(Date.parse(event.occurredAt)),
    ),
  ).toBe(true);
  expect(await call(other, 'me/activity')).toHaveLength(1);
  await call(cv, 'auth/logout-all', {}, 'POST');
  await call(cv, 'auth/login', { ...credentials, password: pass + 'a' });
  const truncated = await call(cv, 'me/activity');
  expect(truncated).toHaveLength(5);
  expect(truncated[1].action).toBe('退出全部设备');
  await Promise.all([cv.dispose(), other.dispose(), p.close()]);
});

test('企业认证退回后修改原资料，历史记录保留提交时的名称', async ({ browser }) => {
  const suffix = randomBytes(5).toString('hex');
  const admin = await loginAdmin();
  const hr = await request.newContext({ baseURL });
  const data = { username: 'hr' + suffix, password: pass, confirm: pass, role: 'EMPLOYER' };
  await call(hr, 'auth/register', data);
  await call(hr, 'auth/login', data);
  const address = 'http://127.0.0.1:18081/employer';
  const original = '原企业名称' + suffix;
  const updated = '更正后的名称' + suffix;
  const description = '软件开发与招聘服务';
  const p = await browser.newPage({
    storageState: await hr.storageState(),
    viewport: { width: 390, height: 844 },
  });
  await p.goto(address);
  await p.getByLabel('企业全称').fill(original);
  await p.getByLabel('企业介绍与认证信息').fill(description);
  await p.getByRole('button', { name: '提交审核', exact: true }).click();
  await expect(p.locator('.submitted')).toContainText(original);
  await p.getByRole('button', { name: '查看审核进度' }).click();
  await expect(p.getByText('资料仍在审核中，无需重复提交')).toBeVisible();
  const selected = (await call(admin, 'admin/reviews?kind=company&page=1')).items.find(
    (item: any) => item.name === original,
  );
  expect(selected).toBeTruthy();
  await call(admin, 'admin/reviews', {
    id: selected.id,
    kind: 'company',
    approve: false,
    note: '请更正登记名称',
  });
  await p.getByRole('button', { name: '查看审核进度' }).click();
  await expect(p).toHaveURL(/auth/);
  await p.close();
  await call(hr, 'me', undefined, 'GET', 401);
  await call(hr, 'auth/login', data);
  const correction = await browser.newPage({ storageState: await hr.storageState() });
  await correction.goto(address);
  await expect(correction.locator('.return-note')).toContainText('请更正登记名称');
  await expect(correction.getByLabel('企业介绍与认证信息')).toHaveValue(description);
  await correction.getByLabel('企业全称').fill(updated);
  await correction.getByRole('button', { name: '重新提交审核' }).click();
  await expect(correction.locator('.submitted')).toContainText(updated);
  await call(admin, 'admin/reviews', { id: selected.id, kind: 'company', approve: true });
  const history = await call(admin, 'admin/review-history?kind=company&page=1');
  expect(
    history.items
      .filter((r: any) => r.target === selected.id)
      .map((r: any) => [r.company, r.decision, !!r.legacy]),
  ).toEqual([
    [updated, 'APPROVED', false],
    [original, 'REJECTED', false],
  ]);
  await Promise.all([correction.close(), admin.dispose(), hr.dispose()]);
});

test('权重版本支持载入试算，阻止过期编辑覆盖，历史岗位维持旧权重', async ({ browser }) => {
  const admin = await loginAdmin();
  const before = await call(admin, 'admin/rule-versions');
  const current = before.extra.current;
  const snapshot = (await call(admin, 'jobs?page=1&size=5')).items[0];
  const p = await browser.newPage({ storageState: await admin.storageState() });
  try {
    await p.goto('http://127.0.0.1:18081/admin/rules');
    const fields = p.locator('.weight-fields input');
    const save = p.getByRole('button', { name: '保存新版本' });
    await expect(fields.first()).toHaveValue(String(current.weights[0]));
    await fields.first().fill('38');
    await expect(save).toBeDisabled();
    await fields.nth(1).fill('22');
    await expect(save).toBeEnabled();
    const update = await call(
      admin,
      'admin/rule-versions?baseVersion=' + current.id,
      [36, 24, 20, 20],
    );
    await save.click();
    await expect(p.getByText(/生效版本已更新/)).toBeVisible();
    await expect(fields.first()).toHaveValue('38');
    expect((await call(admin, 'rules'))[0]).toBe(36);
    await save.click();
    await expect(p.locator('.rule-item').first()).toContainText('38%');
    const next = await call(admin, 'admin/rule-versions');
    expect(next.total).toBe(before.total + 2);
    expect(next.extra.current.id).toBeGreaterThan(update.id);
    expect(next.items[1].weights).toEqual([36, 24, 20, 20]);
    await p.locator('.rule-item').nth(1).getByRole('button', { name: '载入试算' }).click();
    await expect(fields.first()).toHaveValue('36');
    expect((await call(admin, 'rules'))[0]).toBe(38);
    await p.getByRole('button', { name: '撤销修改' }).click();
    await expect(fields.first()).toHaveValue('38');
    if (snapshot)
      expect((await call(admin, 'jobs/' + snapshot.id)).weights).toEqual(snapshot.weights);
  } finally {
    await call(admin, 'admin/rule-versions', current.weights);
    await Promise.all([p.close(), admin.dispose()]);
  }
});

test('首次使用的操作指引、企业准入与审批输入校验', async ({ browser }) => {
  const suffix = randomBytes(4).toString('hex');
  const admin = await loginAdmin();
  const accounts = await Promise.all(
    ['CANDIDATE', 'EMPLOYER'].map(async (role) => {
      const ctx = await request.newContext({ baseURL });
      const body = { username: role.toLowerCase() + suffix, password: pass, confirm: pass, role };
      await call(ctx, 'auth/register', body);
      await call(ctx, 'auth/login', body);
      const page = await browser.newPage({
        storageState: await ctx.storageState(),
        viewport: { width: 360, height: 800 },
      });
      return { page, ctx, body };
    }),
  );
  const [cv, hr] = accounts;
  await cv.page.goto('http://127.0.0.1:18081/applications');
  await expect(cv.page.locator('.intro-flow')).toContainText('还没有投递记录');
  await cv.page.locator('.guide-actions').getByRole('link', { name: '我的收藏' }).click();
  await expect(cv.page.locator('.empty')).toContainText('暂无在招的收藏岗位');
  await cv.page.goto('http://127.0.0.1:18081/applications');
  await cv.page.locator('.guide-actions').getByRole('link', { name: '我的简历' }).click();
  await expect(cv.page.locator('.steps')).toContainText('对照原文校对');
  await hr.page.goto('http://127.0.0.1:18081/candidates');
  await hr.page.locator('.guide-actions').getByRole('link', { name: '查看企业认证' }).click();
  await expect(hr.page.locator('.company-setup')).toBeVisible();
  expect(await hr.page.evaluate(() => document.documentElement.scrollWidth)).toBe(360);
  await call(hr.ctx, 'companies/review-requests', { name: ' ', description: '简介' }, 'POST', 400);
  const company = { name: '验证' + suffix, description: '测试企业申请' };
  await call(hr.ctx, 'companies/review-requests', company);
  const target = (await call(admin, 'admin/reviews')).companies.find(
    (c: any) => c.name === company.name,
  ).id;
  await call(admin, 'admin/reviews', { id: target, kind: 'company', approve: 'true' }, 'POST', 400);
  await call(
    admin,
    'admin/reviews',
    { id: target, kind: 'company', approve: false, note: ' ' },
    'POST',
    400,
  );
  await call(admin, 'admin/reviews', { id: target, kind: 'company', approve: true });
  await call(hr.ctx, 'me', undefined, 'GET', 401);
  await call(hr.ctx, 'auth/login', hr.body);
  const vacancy = await browser.newPage({ storageState: await hr.ctx.storageState() });
  await vacancy.goto('http://127.0.0.1:18081/employer');
  await vacancy.getByRole('button', { name: '创建岗位', exact: true }).click();
  await expect(vacancy.getByText('确认并提交审核')).toBeVisible();
  await call(hr.ctx, 'jobs', { title: '只有岗位名称' }, 'POST', 400);
  await call(hr.ctx, 'admin/rule-versions', undefined, 'GET', 403);
  await Promise.all([
    vacancy.close(),
    cv.page.close(),
    hr.page.close(),
    cv.ctx.dispose(),
    hr.ctx.dispose(),
    admin.dispose(),
  ]);
});
