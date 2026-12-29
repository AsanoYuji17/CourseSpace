import assert from 'node:assert/strict';
import { mkdir, writeFile } from 'node:fs/promises';
import { createRequire } from 'node:module';
import { fileURLToPath } from 'node:url';
import path from 'node:path';

const require = createRequire(import.meta.url);
const { chromium } = require('../.tools/browser/node_modules/playwright');
const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const output = path.join(root, process.env.COURSE_EVIDENCE_ROOT || 'docs/evidence/final/regression', 'content');
await mkdir(output, { recursive: true });
const base = process.env.COURSE_AUTH_BASE_URL;
assert.ok(base, 'Run Test-Browser.ps1: content writes require its exclusive temporary database.');
const browser = await chromium.launch({ channel: 'chrome', headless: true });
const errors = [], expectedHttpErrors = [], externalRequests = [], checks = [];
const expectedStatuses = new Set();
const outline = '/teacher/courses/BC_CONTENT/outline', chapters = '/teacher/courses/BC_CONTENT/chapters';
const studentOutline = '/student/courses/BC_CONTENT/outline';

async function go(page, url) { return page.goto(`${base}${url}`, { waitUntil: 'networkidle' }); }
async function click(page, name) { await page.getByRole('button', { name, exact: true }).click(); await page.waitForLoadState('networkidle'); }
async function link(page, name) { await page.getByRole('link', { name, exact: true }).click(); await page.waitForLoadState('networkidle'); }
async function shot(page, name) { await page.screenshot({ path: path.join(output, `${name}.png`), fullPage: true }); }
function watch(page) {
  page.on('pageerror', error => errors.push(error.message));
  page.on('dialog', async dialog => {
    // These scenarios intentionally leave rejected forms; the navigation suite tests both choices.
    if (dialog.type() === 'beforeunload') return dialog.accept();
    errors.push(`Unexpected dialog: ${dialog.message()}`); await dialog.dismiss();
  });
  page.on('console', message => {
    if (message.type() === 'error' && ![...expectedStatuses].some(code => message.text().includes(String(code)))) errors.push(message.text());
  });
  page.on('response', response => {
    if (response.status() >= 400) {
      if (expectedStatuses.has(response.status())) expectedHttpErrors.push({ status: response.status(), path: new URL(response.url()).pathname });
      else errors.push(`${response.status()} ${response.url()}`);
    }
  });
}
async function signIn(username) {
  const context = await browser.newContext({ viewport: { width: 1440, height: 1000 }, serviceWorkers: 'block' });
  await context.route('**/*', async route => {
    if (new URL(route.request().url()).origin === new URL(base).origin) await route.continue();
    else { externalRequests.push(route.request().url()); await route.abort(); }
  });
  const page = await context.newPage(); watch(page);
  await go(page, '/login'); await page.getByLabel('账号', { exact: true }).fill(username);
  await page.getByLabel('密码', { exact: true }).fill('Demo@2026'); await click(page, '登录');
  assert.equal(new URL(page.url()).pathname, username === 'admin' ? '/admin' : username.startsWith('BC_S') ? '/student' : '/teacher');
  return { context, page };
}
async function denied(page, path, name) {
  expectedStatuses.add(403);
  const response = await go(page, path); assert.equal(response.status(), 403);
  assert.ok(await page.getByRole('button', { name: '退出登录', exact: true }).isVisible());
  const html = await page.content(); assert.ok(!html.includes('仅选课可读')); assert.ok(!html.includes('https://example.com/shared'));
  if (name) await shot(page, name);
  expectedStatuses.delete(403);
}
async function fill(page, position, title, body, url = '') {
  await page.getByLabel('章节序号', { exact: true }).fill(position); await page.getByLabel('章节标题', { exact: true }).fill(title);
  await page.getByLabel('章节正文', { exact: true }).fill(body); await page.getByLabel('外部资料链接（可选）', { exact: true }).fill(url);
}

try {
  const owner = await signIn('BC_OWNER'), next = await signIn('BC_NEXT'), first = await signIn('BC_S1'), second = await signIn('BC_S2'), empty = await signIn('BC_S3');
  await link(next.page, '教学内容'); assert.ok((await next.page.locator('body').innerText()).includes('暂无负责或授课的课程。'));
  await link(owner.page, '教学内容'); assert.ok((await owner.page.locator('body').innerText()).includes('共享教学内容测试'));
  await link(owner.page, '共享教学内容测试'); assert.ok(await owner.page.getByRole('link', { name: '发布章节', exact: true }).isVisible());
  const chapterUrl = await owner.page.getByRole('link', { name: '共享课程第一章', exact: true }).getAttribute('href');
  const id = chapterUrl.split('/').at(-1), studentChapter = `/student/courses/BC_CONTENT/chapters/${id}`;
  await shot(owner.page, 'owner-outline');
  checks.push('a course owner without any teaching assignment can find and maintain the shared course');

  await go(empty.page, studentOutline);
  assert.ok((await empty.page.locator('ol').innerText()).includes('共享课程第一章'));
  assert.equal(await empty.page.locator('ol a').count(), 0);
  assert.ok(!(await empty.page.content()).includes('仅选课可读')); assert.ok(!(await empty.page.content()).includes('https://example.com/shared'));
  await shot(empty.page, 'pre-enrollment-outline');
  await denied(empty.page, studentChapter, 'unselected-direct-denied');
  checks.push('before enrollment only the outline titles are returned; direct chapter requests deny body and link access');

  for (const person of [first, second]) {
    await go(person.page, studentOutline); await link(person.page, '共享课程第一章');
    assert.ok((await person.page.locator('article').innerText()).includes('仅选课可读：两个教学班共用的中文正文。'));
    assert.equal(await person.page.getByRole('link', { name: 'https://example.com/shared', exact: true }).getAttribute('rel'), 'noopener noreferrer');
  }
  await shot(first.page, 'student-shared-body');
  const instructor = await signIn('T002'); await go(instructor.page, outline);
  assert.equal(await instructor.page.getByRole('link', { name: '发布章节', exact: true }).count(), 0);
  await shot(instructor.page, 'instructor-read-only'); await link(instructor.page, '共享课程第一章');
  assert.ok((await instructor.page.locator('article').innerText()).includes('仅选课可读'));
  await denied(instructor.page, `${chapters}/${id}/edit`);
  checks.push('students from two classes and an assigned instructor read the same body; teaching alone gives no edit access');

  await go(owner.page, `${chapters}/new`);
  await fill(owner.page, '2', '浏览器发布章节', '初版正文\n第二行中文', 'https://example.com/new');
  await owner.page.setViewportSize({ width: 390, height: 844 });
  assert.ok(await owner.page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)); await shot(owner.page, 'chapter-form-mobile');
  await owner.page.setViewportSize({ width: 1440, height: 1000 }); await shot(owner.page, 'chapter-form-desktop'); await click(owner.page, '发布章节');
  assert.equal(new URL(owner.page.url()).pathname, outline);
  const newPath = await owner.page.getByRole('link', { name: '浏览器发布章节', exact: true }).getAttribute('href');
  const newId = newPath.split('/').at(-1);
  await go(owner.page, `${newPath}/edit`);
  const escapedTitle = '<img src=x onerror=alert(1)> 文本标题';
  await fill(owner.page, '3', escapedTitle, '<script>alert("不执行")</script>\n修改后的中文正文 & 字符', 'https://example.com/?x=1&y=2'); await click(owner.page, '保存章节');
  await go(second.page, `/student/courses/BC_CONTENT/chapters/${newId}`);
  assert.ok((await second.page.locator('article').innerText()).includes('<script>alert("不执行")</script>'));
  assert.equal(await second.page.locator('article script, article img').count(), 0); await shot(second.page, 'escaped-plain-text');
  await second.page.setViewportSize({ width: 390, height: 844 });
  assert.ok(await second.page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)); await shot(second.page, 'chapter-body-mobile');
  await second.page.setViewportSize({ width: 1440, height: 1000 });
  checks.push('publish and edit persist shared Chinese text; HTML stays escaped; desktop and mobile forms and reading pages fit');

  await go(owner.page, `${chapters}/new`); await fill(owner.page, '1', '重复章节', '不应覆盖');
  expectedStatuses.add(409); await click(owner.page, '发布章节');
  assert.ok((await owner.page.getByRole('alert').innerText()).includes('序号已被使用')); await shot(owner.page, 'duplicate-position'); expectedStatuses.delete(409);
  const csrf = await owner.page.locator('input[name=_csrf]').first().inputValue();
  const invalid = await owner.page.request.post(`${base}${chapters}`, { form: { _csrf: csrf, position: '4', title: '非法链接', body: '不应保存', externalUrl: 'javascript:alert(1)' } });
  assert.equal(invalid.status(), 400); assert.ok((await invalid.text()).includes('http 或 https'));
  expectedHttpErrors.push({ status: 400, path: chapters });
  checks.push('duplicate positions and unsafe external URL schemes are rejected without replacing existing chapters');

  const staleEdit = await owner.context.newPage(), staleDelete = await owner.context.newPage(), staleCreate = await owner.context.newPage();
  for (const page of [staleEdit, staleDelete, staleCreate]) watch(page);
  await go(staleEdit, `${chapters}/${id}/edit`); await go(staleDelete, `${chapters}/${id}/delete`); await go(staleCreate, `${chapters}/new`);
  await fill(staleCreate, '5', '过期负责人发布', '不应保存');
  const admin = await signIn('admin'); await go(admin.page, '/admin/courses/BC_CONTENT/edit');
  await admin.page.getByLabel('课程负责人', { exact: true }).selectOption('BC_NEXT'); await click(admin.page, '保存');
  expectedStatuses.add(403);
  for (const [page, button] of [[staleEdit, '保存章节'], [staleDelete, '确认删除'], [staleCreate, '发布章节']]) {
    await click(page, button); assert.ok((await page.getByRole('alert').innerText()).includes('没有该内容的访问或维护权限'));
    assert.ok(await page.getByRole('button', { name: '退出登录', exact: true }).isVisible());
  }
  await shot(staleEdit, 'old-owner-stale-session-denied'); expectedStatuses.delete(403);
  await go(next.page, `${chapters}/${id}/edit`); assert.ok((await next.page.getByLabel('章节正文', { exact: true }).inputValue()).includes('仅选课可读'));
  await next.page.getByLabel('章节正文', { exact: true }).fill('接任负责人更新的共享正文。'); await click(next.page, '保存章节');
  await shot(next.page, 'new-owner-takes-content');
  await go(second.page, studentChapter); assert.ok((await second.page.locator('article').innerText()).includes('接任负责人更新'));
  checks.push('administrator ownership transfer preserves chapters and live sessions; all three stale owner writes fail, and the new owner edits existing content without teaching');

  await go(first.page, '/student/enrollments');
  await first.page.locator('tbody tr').filter({ hasText: '共享教学内容测试' }).getByRole('link', { name: '退课', exact: true }).click();
  await first.page.waitForLoadState('networkidle'); await click(first.page, '确认退课');
  await denied(first.page, studentChapter, 'dropped-student-direct-denied');
  await go(first.page, studentOutline); assert.equal(await first.page.locator('ol a').count(), 0); await shot(first.page, 'dropped-student-outline');
  await go(second.page, studentChapter); assert.ok((await second.page.locator('article').innerText()).includes('接任负责人更新'));
  checks.push('drop immediately revokes the same session direct chapter access and removes links; another enrolled student keeps access');

  await go(next.page, `${chapters}/${newId}/delete`); await shot(next.page, 'delete-shared-confirmation'); await click(next.page, '确认删除');
  await go(second.page, studentOutline); assert.equal(await second.page.getByRole('link', { name: escapedTitle, exact: true }).count(), 0);
  await denied(second.page, `/student/courses/BC_CONTENT/chapters/${newId}`);
  checks.push('confirmed chapter deletion removes it from every class and invalidates its direct detail URL');
  assert.deepEqual(errors, []); assert.deepEqual(externalRequests, []);
  const result = { checkedAt: new Date().toISOString(), browser: await browser.version(), passed: checks.length, failed: 0, checks,
    unexpectedConsoleErrors: errors, expectedHttpErrors, externalRequests, fixture: 'exclusive temporary SQL Server database; no demo writes; all external requests blocked' };
  await writeFile(path.join(output, 'content-browser-result.json'), JSON.stringify(result, null, 2) + '\n'); console.log(JSON.stringify(result, null, 2));
} finally { await browser.close(); }
