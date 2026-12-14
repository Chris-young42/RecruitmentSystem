import { test, expect, request, type APIRequestContext } from '@playwright/test';
import { randomBytes } from 'node:crypto';

test('PDF 本地、校对、列表预览及原件隔离', async ({ browser, page }) => {
  const sample = await browser.newPage();
  await sample.setContent(`<style>body{font-family:"Microsoft YaHei",sans-serif;margin:60px;color:#213452}h1{color:#1264ca}h2{border-bottom:1px solid #cadeed;padding-bottom:16px;margin-top:45px}p{line-height:2}article{break-before:page}</style>
    <h1>林知夏　|　前端开发工程师</h1><p>上海　·　3 年经验</p>
    <h2>专业技能</h2><p>Vue 3、TypeScript、Playwright、CSS</p>
    <h2>工作经历</h2><p>2022.07 – 2025.07　前端开发工程师<br>负责企业招聘工作台的交互设计与开发。</p>
    <article><h1>项目经历</h1><h2>招聘管理系统</h2><p>实现 PDF 预览与简历字段校对，支持多页切换、缩放。</p></article>`);
  const buffer = await sample.pdf({ format: 'A4' });
  await sample.close();
  const account = async (user: APIRequestContext, role = 'CANDIDATE') => {
    const auth = {
      username: 'pdf' + randomBytes(5).toString('hex'),
      password: randomBytes(14).toString('hex'),
      role,
    };
    for (const action of ['register', 'login']) {
      const token = await (await user.get('/api/v1/auth/csrf')).json();
      const r = await user.post('/api/v1/auth/' + action, {
        data: { ...auth, confirm: auth.password },
        headers: { 'X-CSRF-TOKEN': token.token },
      });
      expect(r.ok()).toBeTruthy();
    }
  };
  await account(page.request);
  await page.goto('/resumes');
  await page.getByRole('button', { name: '新建简历' }).click();
  await page
    .locator('input[type=file]')
    .setInputFiles({ name: 'resume.pdf', mimeType: 'application/pdf', buffer });
  const pdf = page.locator('.pdf-frame:visible').last();
  const ready = async (n: number) => {
    await expect(pdf.locator('canvas')).toHaveAttribute('aria-label', 'PDF 第 ' + n + ' 页');
    await expect(pdf.locator('.pdf-message')).toHaveCount(0);
    expect(
      await pdf.locator('canvas').evaluate((el: HTMLCanvasElement) =>
        el
          .getContext('2d')!
          .getImageData(0, 0, el.width, el.height)
          .data.some((channel) => channel < 100),
      ),
    ).toBeTruthy();
  };
  await page.getByRole('button', { name: '预览 PDF' }).click();
  await ready(1);
  await pdf.getByLabel('下一页').click();
  await ready(2);
  await pdf.getByLabel('放大', { exact: true }).click();
  await expect(pdf.getByText('125%')).toBeVisible();
  await pdf.getByLabel('适应宽度').click();
  await page.keyboard.press('Escape');
  await page.getByText('继续校对').click();
  await ready(1);
  await expect(page.getByText('校对字段', { exact: true }).last()).toBeVisible();
  await page.getByText('提取文本', { exact: true }).click();
  await expect(page.locator('#b2')).toContainText('招聘管理系统');
  await page.getByText('PDF 原件', { exact: true }).click();
  await ready(1);
  await pdf.getByLabel('展开预览').click();
  await expect(page.getByRole('dialog')).toBeVisible();
  await ready(1);
  await page.keyboard.press('Escape');
  await page.getByText('返回我的简历').click();
  await page.setViewportSize({ width: 390, height: 844 });
  await page.getByRole('button', { name: '预览 PDF' }).click();
  await ready(1);
  await pdf.getByLabel('下一页').click();
  await ready(2);
  await pdf.getByLabel('跳转页码').fill('1');
  await pdf.getByLabel('跳转页码').press('Enter');
  await ready(1);
  expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBe(390);
  const [cv] = await (await page.request.get('/api/v1/resumes')).json();
  const path = '/api/v1/resumes/' + cv.resumeId + '/file?preview=true';
  const other = await request.newContext({ baseURL: 'http://127.0.0.1:18081' });
  await account(other);
  expect((await other.get(path)).status()).toBe(404);
  await other.dispose();
  const hr = await request.newContext({ baseURL: 'http://127.0.0.1:18081' });
  await account(hr, 'EMPLOYER');
  expect((await hr.get(path)).status()).toBe(403);
  await hr.dispose();
});
