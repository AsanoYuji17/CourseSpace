import assert from 'node:assert/strict';
import { mkdir, writeFile } from 'node:fs/promises';
import { createRequire } from 'node:module';
import { fileURLToPath } from 'node:url';
import path from 'node:path';

const require = createRequire(import.meta.url);
const { chromium } = require('../.tools/browser/node_modules/playwright');
const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const output = path.join(root, process.env.COURSE_EVIDENCE_ROOT || 'docs/evidence/final/regression', 'identity');
await mkdir(output, { recursive: true });
const base = process.env.COURSE_AUTH_BASE_URL;
assert.ok(base, 'Run scripts/Test-Browser.ps1 to use the disposable authentication test database.');
const browser = await chromium.launch({ channel: 'chrome', headless: true });
const errors = [];
const externalRequests = [];
const expectedHttpErrors = [];
const checks = [];

async function contextFor(url = base) {
  const context = await browser.newContext({ viewport: { width: 1280, height: 900 }, serviceWorkers: 'block' });
  await context.route('**/*', async route => {
    if (new URL(route.request().url()).origin === new URL(url).origin) await route.continue();
    else { externalRequests.push(route.request().url()); await route.abort(); }
  });
  const page = await context.newPage();
  page.on('pageerror', error => errors.push(error.message));
  page.on('console', message => {
    // This scenario intentionally displays one forbidden-response page.
    if (message.type() === 'error' && !message.text().includes('403')) errors.push(message.text());
  });
  page.on('response', response => {
    if (response.status() === 403) expectedHttpErrors.push({ status: 403, path: new URL(response.url()).pathname });
    else if (response.status() >= 400) errors.push(`${response.status()} ${response.url()}`);
  });
  return { context, page };
}

async function submit(page, username, password = 'Demo@2026') {
  await page.getByLabel('账号', { exact: true }).fill(username);
  await page.getByLabel('密码', { exact: true }).fill(password);
  await page.getByRole('button', { name: '登录', exact: true }).click();
  await page.waitForLoadState('networkidle');
}

try {
  const { context, page } = await contextFor();
  await page.goto(`${base}/admin`, { waitUntil: 'networkidle' });
  assert.equal(new URL(page.url()).pathname, '/login');
  assert.equal(await page.locator('input[name=_csrf]').count(), 1);
  await page.screenshot({ path: path.join(output, 'login-desktop.png'), fullPage: true });
  await page.getByRole('button', { name: '登录', exact: true }).click();
  assert.equal(new URL(page.url()).pathname, '/login');
  assert.equal(await page.locator('#username').evaluate(element => element.validity.valueMissing), true);
  await page.setViewportSize({ width: 390, height: 844 });
  assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth));
  await page.screenshot({ path: path.join(output, 'login-mobile.png'), fullPage: true });
  checks.push('anonymous private URL redirects to real login; empty form is blocked; mobile form fits');

  await submit(page, 'S001', 'wrong');
  assert.equal(new URL(page.url()).search, '?error');
  assert.equal(await page.getByRole('alert').innerText(), '账号或密码错误，或账号不可用。');
  assert.equal(await page.locator('#password').inputValue(), '');
  await page.screenshot({ path: path.join(output, 'login-error.png'), fullPage: true });
  checks.push('wrong password: generic error and cleared password');
  await submit(page, 'S003');
  assert.equal(new URL(page.url()).search, '?error');
  assert.equal(await page.getByRole('alert').innerText(), '账号或密码错误，或账号不可用。');
  checks.push('disabled account in disposable database cannot log in');
  await context.close();

  for (const [username, home, label, name] of [
    ['admin', '/admin', '管理员', '管理员'], ['T001', '/teacher', '教师', '张老师'], ['S001', '/student', '学生', '演示学生甲']
  ]) {
    const { context: roleContext, page: rolePage } = await contextFor();
    await rolePage.goto(`${base}/login`, { waitUntil: 'networkidle' });
    const oldSession = (await roleContext.cookies()).find(cookie => cookie.name === 'JSESSIONID').value;
    await submit(rolePage, username);
    assert.equal(new URL(rolePage.url()).pathname, home);
    assert.equal(await rolePage.getByRole('heading', { level: 1 }).innerText(), `${label}${username === 'admin' ? '' : '个人'}主页`);
    assert.ok((await rolePage.locator('dl').innerText()).includes(name));
    assert.ok((await rolePage.locator('dl').innerText()).includes(username));
    const session = (await roleContext.cookies()).find(cookie => cookie.name === 'JSESSIONID');
    assert.notEqual(session.value, oldSession);
    assert.equal(session.httpOnly, true);
    assert.equal(session.sameSite, 'Lax');
    assert.ok(!(await rolePage.content()).includes('Demo@2026'));
    await rolePage.screenshot({ path: path.join(output, `${label}-home.png`), fullPage: true });
    await rolePage.getByRole('link', { name: '全部课程与教学班', exact: true }).click();
    await rolePage.waitForLoadState('networkidle');
    assert.equal(await rolePage.locator('tbody tr').count(), 4);
    assert.ok(await rolePage.getByRole('link', { name: username === 'admin' ? '管理员主页' : '个人主页', exact: true }).isVisible());
    await rolePage.getByRole('link', { name: username === 'admin' ? '管理员主页' : '个人主页', exact: true }).click();
    await rolePage.waitForLoadState('networkidle');
    if (username === 'S001') {
      await rolePage.goto(`${base}/admin`, { waitUntil: 'networkidle' });
      assert.equal(await rolePage.getByRole('heading', { level: 1 }).innerText(), '无法访问此页面');
      await rolePage.screenshot({ path: path.join(output, 'forbidden.png'), fullPage: true });
      await rolePage.getByRole('link', { name: '返回主页', exact: true }).click();
      await rolePage.waitForLoadState('networkidle');
      assert.equal(new URL(rolePage.url()).pathname, '/student');
      checks.push('student direct request to administrator page: real HTTP 403, return link restores student home');
    }
    await rolePage.getByRole('button', { name: '退出登录', exact: true }).click();
    await rolePage.waitForLoadState('networkidle');
    assert.equal(new URL(rolePage.url()).pathname, '/login');
    assert.equal(await rolePage.getByRole('status').innerText(), '已退出登录。');
    await rolePage.screenshot({ path: path.join(output, `${label}-logout.png`), fullPage: true });
    await rolePage.goto(`${base}${home}`, { waitUntil: 'networkidle' });
    assert.equal(new URL(rolePage.url()).pathname, '/login');
    checks.push(`${label}: database login, session rotation and cookie flags, correct home, catalog navigation, POST logout and private-page denial afterwards`);
    await roleContext.close();
  }

  const failureBase = process.env.COURSE_ERROR_BASE_URL;
  if (failureBase) {
    const { context: failureContext, page: failurePage } = await contextFor(failureBase);
    await failurePage.goto(`${failureBase}/login`, { waitUntil: 'networkidle' });
    await submit(failurePage, 'admin');
    assert.equal(new URL(failurePage.url()).search, '?unavailable');
    assert.equal(await failurePage.getByRole('alert').innerText(), '暂时无法登录，请稍后重试。');
    await failurePage.screenshot({ path: path.join(output, 'login-database-unavailable.png'), fullPage: true });
    checks.push('real authentication database outage: login remains available and shows a generic service error');
    await failureContext.close();
  }
  assert.deepEqual(errors, []);
  assert.deepEqual(externalRequests, []);
  const result = { checkedAt: new Date().toISOString(), browser: await browser.version(), passed: checks.length, failed: 0,
    checks, unexpectedConsoleErrors: errors, expectedHttpErrors, externalRequests, fixture: 'temporary seeded SQL Server database; demo database unchanged' };
  await writeFile(path.join(output, 'auth-browser-result.json'), JSON.stringify(result, null, 2) + '\n');
  console.log(JSON.stringify(result, null, 2));
} finally { await browser.close(); }
