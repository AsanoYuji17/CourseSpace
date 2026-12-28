import assert from 'node:assert/strict';
import { mkdir, writeFile } from 'node:fs/promises';
import { createRequire } from 'node:module';
import { fileURLToPath } from 'node:url';
import path from 'node:path';

const require = createRequire(import.meta.url);
const { chromium } = require('../.tools/browser/node_modules/playwright');
const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const output = path.join(root, process.env.COURSE_EVIDENCE_ROOT || 'docs/evidence/final/regression', 'enrollment');
await mkdir(output, { recursive: true });
const base = process.env.COURSE_AUTH_BASE_URL;
assert.ok(base, 'Run Test-Browser.ps1: enrollment writes require its exclusive temporary database.');
const browser = await chromium.launch({ channel: 'chrome', headless: true });
const errors = [], expectedHttpErrors = [], externalRequests = [], checks = [];
const expectedStatuses = new Set();

async function contextFor(username) {
  const context = await browser.newContext({ viewport: { width: 1440, height: 1000 }, serviceWorkers: 'block' });
  await context.route('**/*', async route => {
    if (new URL(route.request().url()).origin === new URL(base).origin) await route.continue();
    else { externalRequests.push(route.request().url()); await route.abort(); }
  });
  function watch(page) {
    page.on('pageerror', error => errors.push(error.message));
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
  const page = await context.newPage(); watch(page);
  await go(page, '/login'); await page.getByLabel('账号', { exact: true }).fill(username);
  await page.getByLabel('密码', { exact: true }).fill('Demo@2026'); await click(page, '登录');
  assert.equal(new URL(page.url()).pathname, username === 'admin' ? '/admin' : '/student');
  return { context, page, watch };
}
async function go(page, url) { await page.goto(`${base}${url}`, { waitUntil: 'networkidle' }); }
async function click(page, label) { await page.getByRole('button', { name: label, exact: true }).click(); await page.waitForLoadState('networkidle'); }
async function link(page, label) { await page.getByRole('link', { name: label, exact: true }).click(); await page.waitForLoadState('networkidle'); }
async function screenshot(page, name) { await page.screenshot({ path: path.join(output, `${name}.png`), fullPage: true }); }
function row(page, title, teacher) {
  let result = page.locator('tbody tr').filter({ hasText: title });
  return teacher ? result.filter({ hasText: teacher }) : result;
}
async function choose(page, title, teacher) {
  await row(page, title, teacher).getByRole('button', { name: '选课', exact: true }).click();
  await page.waitForLoadState('networkidle');
}
async function withdraw(page, title) {
  await go(page, '/student/enrollments'); await row(page, title).getByRole('link', { name: '退课', exact: true }).click();
  await page.waitForLoadState('networkidle'); await click(page, '确认退课');
}

try {
  const first = await contextFor('S004'), second = await contextFor('S005');
  await link(first.page, '我的课程'); assert.ok((await first.page.locator('body').innerText()).includes('你还没有选课。'));
  await screenshot(first.page, 'my-courses-empty');
  await go(first.page, '/student/courses/DB101/outline');
  assert.ok((await first.page.locator('ol').innerText()).includes('关系模型与完整性'));
  assert.ok(!(await first.page.content()).includes('仅选课后可见'));
  assert.ok(!(await first.page.content()).includes('https://learn.microsoft.com/sql/'));
  await screenshot(first.page, 'course-outline');
  checks.push('student navigation, empty personal schedule and chapter-title-only pre-enrollment outline');

  await go(first.page, '/student/classes'); await screenshot(first.page, 'available-classes');
  await first.page.setViewportSize({ width: 390, height: 844 });
  assert.ok(await first.page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth));
  const scroller = first.page.getByLabel('学生教学班列表', { exact: true });
  await scroller.evaluate(element => { element.scrollLeft = element.scrollWidth; });
  assert.ok(await scroller.evaluate(element => element.scrollLeft > 0));
  await screenshot(first.page, 'classes-mobile-scrolled');
  await first.page.setViewportSize({ width: 1440, height: 1000 });
  await scroller.evaluate(element => { element.scrollLeft = 0; });
  const stale = await first.context.newPage(); first.watch(stale); await go(stale, '/student/classes');
  await choose(first.page, '浏览器选课课程', '张老师');
  assert.equal(new URL(first.page.url()).pathname, '/student/enrollments');
  assert.equal(await first.page.locator('tbody tr').count(), 1);
  await screenshot(first.page, 'selected-course');
  expectedStatuses.add(409);
  await choose(stale, '浏览器选课课程', '李老师');
  assert.ok((await stale.getByRole('alert').innerText()).includes('该学期已选这门课程'));
  await screenshot(stale, 'duplicate-cross-class'); expectedStatuses.delete(409);
  checks.push('real enrollment updates personal schedule; a stale second-class form is rejected; mobile table stays within its scroll region');

  await row(first.page, '浏览器选课课程').getByRole('link', { name: '退课', exact: true }).click();
  await first.page.waitForLoadState('networkidle'); await screenshot(first.page, 'drop-confirmation');
  await click(first.page, '确认退课');
  assert.ok((await first.page.locator('body').innerText()).includes('你还没有选课。'));
  await go(first.page, '/student/classes');
  assert.equal((await row(first.page, '浏览器选课课程', '张老师').locator('td').nth(3).innerText()).replace(/\s+/g, ''), '2/0/2');
  await choose(first.page, '浏览器选课课程', '李老师');
  assert.ok((await first.page.locator('tbody').innerText()).includes('李老师'));
  await screenshot(first.page, 'reselected-course');
  await link(second.page, '我的课程'); assert.ok((await second.page.locator('body').innerText()).includes('你还没有选课。'));
  checks.push('drop confirmation releases the seat, another teacher can be selected, and another student cannot see the first students enrollment');

  await go(first.page, '/student/classes');
  for (const [term, code, title] of [['DEMO_CLOSED', 'B_CLOSED', '浏览器截止课程'], ['B_FUTURE', 'B_FUTURE', '浏览器未来课程']]) {
    assert.equal(await row(first.page, title).getByRole('button', { name: '选课', exact: true }).count(), 0);
    const csrf = await first.page.locator('input[name=_csrf]').first().inputValue();
    const response = await first.page.request.post(`${base}/student/classes/${term}/${code}/01/enroll`, { form: { _csrf: csrf } });
    assert.equal(response.status(), 409); assert.ok((await response.text()).includes('当前不在该学期的选退课时间内'));
    expectedHttpErrors.push({ status: 409, path: `/student/classes/${term}/${code}/01/enroll` });
  }
  checks.push('before-start and after-cutoff classes have no action button and direct requests are still refused');

  await go(first.page, '/student/classes'); await go(second.page, '/student/classes');
  const target = '/student/classes/B_OPEN/B_RACE/01/enroll';
  const oneResponse = first.page.waitForResponse(response => new URL(response.url()).pathname === target && response.request().method() === 'POST');
  const twoResponse = second.page.waitForResponse(response => new URL(response.url()).pathname === target && response.request().method() === 'POST');
  expectedStatuses.add(409);
  await Promise.all([choose(first.page, '浏览器抢课课程'), choose(second.page, '浏览器抢课课程')]);
  const statuses = [(await oneResponse).status(), (await twoResponse).status()];
  assert.deepEqual([...statuses].sort(), [302, 409]);
  const winner = statuses[0] === 302 ? first : second, loser = winner === first ? second : first;
  assert.ok((await loser.page.getByRole('alert').innerText()).includes('已满'));
  await screenshot(winner.page, 'last-seat-winner'); await screenshot(loser.page, 'last-seat-loser');
  expectedStatuses.delete(409);
  await go(loser.page, '/student/classes');
  assert.equal((await row(loser.page, '浏览器抢课课程').locator('td').nth(3).innerText()).replace(/\s+/g, ''), '1/1/0');
  await withdraw(winner.page, '浏览器抢课课程'); await go(loser.page, '/student/classes');
  await choose(loser.page, '浏览器抢课课程');
  assert.ok((await loser.page.locator('tbody').innerText()).includes('浏览器抢课课程'));
  checks.push('two real browser sessions compete for one seat: exactly one succeeds; the loser can enroll after the winner drops');

  const admin = await contextFor('admin'); await go(admin.page, '/admin/classes');
  const adminRow = row(admin.page, '浏览器抢课课程');
  assert.deepEqual((await adminRow.locator('td').allTextContents()).slice(4, 7), ['1', '1', '0']);
  await screenshot(admin.page, 'admin-live-counts');
  checks.push('administrator teaching-class counts immediately reflect the successful student transaction');
  assert.deepEqual(errors, []); assert.deepEqual(externalRequests, []);
  const result = { checkedAt: new Date().toISOString(), browser: await browser.version(), passed: checks.length, failed: 0,
    checks, raceStatuses: statuses, unexpectedConsoleErrors: errors, expectedHttpErrors, externalRequests,
    fixture: 'exclusive temporary SQL Server database; all enrollment writes stay outside the demo database' };
  await writeFile(path.join(output, 'enrollment-browser-result.json'), JSON.stringify(result, null, 2) + '\n');
  console.log(JSON.stringify(result, null, 2));
} finally { await browser.close(); }
