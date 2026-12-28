import assert from 'node:assert/strict';
import { mkdir, writeFile } from 'node:fs/promises';
import { createRequire } from 'node:module';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
const require = createRequire(import.meta.url);
const { chromium } = require('../.tools/browser/node_modules/playwright');
const base = process.env.COURSE_RESTORED_BASE_URL;
assert.ok(base, 'Run Test-BackupRestore.ps1 against its exclusively restored database.');
const output = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../docs/evidence/final/restored');
await mkdir(output, { recursive: true });
const browser = await chromium.launch({ channel: 'chrome', headless: true });
const errors = [], external = [], checks = [];
try {
  for (const [username, target, screenshot] of [
    ['admin', '/admin/classes', 'restored-admin'],
    ['T001', '/teacher/classes/DEMO_CLOSED/DB101/01', 'restored-teacher-roster'],
    ['S002', '/student/grades', 'restored-student-zero'],
    ['S003', '/student/grades', 'restored-student-full']
  ]) {
    const context = await browser.newContext({ viewport: { width: 1440, height: 1000 }, serviceWorkers: 'block' });
    await context.route('**/*', async route => {
      if (new URL(route.request().url()).origin === new URL(base).origin) await route.continue();
      else { external.push(route.request().url()); await route.abort(); }
    });
    const page = await context.newPage();
    page.on('pageerror', error => errors.push(error.message));
    page.on('console', message => { if (message.type() === 'error') errors.push(message.text()); });
    page.on('response', response => { if (response.status() >= 400) errors.push(`${response.status()} ${response.url()}`); });
    await page.goto(`${base}/courses`, { waitUntil: 'networkidle' });
    assert.ok((await page.locator('body').innerText()).includes('数据库原理'));
    assert.ok(!(await page.content()).includes('仅选课后可见'));
    await page.getByRole('link', { name: '登录', exact: true }).click();
    await page.getByLabel('账号', { exact: true }).fill(username); await page.getByLabel('密码', { exact: true }).fill('Demo@2026');
    await page.getByRole('button', { name: '登录', exact: true }).click(); await page.waitForLoadState('networkidle');
    await page.goto(`${base}${target}`, { waitUntil: 'networkidle' });
    const text = await page.locator('tbody').innerText();
    if (username === 'admin') assert.ok(text.includes('张老师') && text.includes('李老师'));
    if (username === 'T001') assert.ok(text.includes('未录入') && text.includes('S001') && text.includes('S002') && text.includes('S003'));
    if (username.startsWith('S')) {
      const closed = page.locator('tbody tr').filter({ hasText: 'DEMO_CLOSED' }).filter({ hasText: 'DB101' });
      assert.equal(await closed.locator('td').last().innerText(), username === 'S002' ? '0' : '100');
    }
    assert.equal((await page.request.get(`${base}/vendor/bootstrap/bootstrap.min.css`)).status(), 200);
    await page.screenshot({ path: path.join(output, `${screenshot}.png`), fullPage: true });
    await page.getByRole('button', { name: '退出登录', exact: true }).click(); await page.waitForLoadState('networkidle');
    assert.equal(new URL(page.url()).pathname, '/login');
    checks.push(`${username}: restored real database login, authorized read, packaged CSS and POST logout`);
    await context.close();
  }
  assert.deepEqual(errors, []); assert.deepEqual(external, []);
  const result = { checkedAt: new Date().toISOString(), browser: await browser.version(), passed: checks.length, failed: 0,
    checks, unexpectedConsoleErrors: errors, externalRequests: external,
    mode: 'fresh packaged JAR after actual restore; all browser external requests blocked; no Maven build or database seeding; read-only business operations' };
  await writeFile(path.join(output, 'restored-browser-result.json'), JSON.stringify(result, null, 2) + '\n');
  console.log(JSON.stringify(result, null, 2));
} finally { await browser.close(); }
