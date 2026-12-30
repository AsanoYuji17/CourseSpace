import assert from 'node:assert/strict';
import fs from 'node:fs/promises';
import path from 'node:path';
import { createRequire } from 'node:module';
const require = createRequire(import.meta.url);
const { chromium } = require('../.tools/browser/node_modules/playwright');
const [mode, firstBase, secondBase, output] = process.argv.slice(2);
assert.ok(['delete', 'compare'].includes(mode));
assert.ok(firstBase && output);
await fs.mkdir(output, { recursive: true });
const browser = await chromium.launch({ channel: 'chrome', headless: true });
const errors = [];
const checks = [];
try {
  const context = await browser.newContext({ viewport: { width: 1440, height: 1000 } });
  async function pageAt(base, username) {
    const page = await context.newPage();
    page.on('pageerror', error => errors.push(error.message));
    page.on('console', message => { if (message.type() === 'error') errors.push(message.text()); });
    page.on('response', response => { if (response.status() >= 400) errors.push(`${response.status()} ${response.url()}`); });
    await page.goto(`${base}/courses`, { waitUntil: 'networkidle' });
    assert.equal(await page.locator('tbody tr').count(), 12);
    await page.screenshot({ path: path.join(output, `${mode}-${username}-catalog.png`), fullPage: true });
    await page.goto(`${base}/login`);
    await page.getByLabel('账号', { exact: true }).fill(username);
    await page.getByLabel('密码', { exact: true }).fill(process.env.COURSE_DEMO_PASSWORD);
    await Promise.all([
      page.waitForURL(`${base}/${username === 'admin' ? 'admin' : 'teacher'}`),
      page.getByRole('button', { name: '登录', exact: true }).click()
    ]);
    return page;
  }
  if (mode === 'delete') {
    const teacher = await pageAt(firstBase, 'T001');
    await teacher.goto(`${firstBase}/teacher/courses/DB101/outline`);
    assert.equal(await teacher.locator('main ol > li').count(), 5);
    await teacher.screenshot({ path: path.join(output, '01-before-delete.png'), fullPage: true });
    await teacher.getByRole('link', { name: '删除', exact: true }).first().click();
    await teacher.screenshot({ path: path.join(output, '02-confirm-delete.png'), fullPage: true });
    await teacher.getByRole('button', { name: '确认删除', exact: true }).click();
    await teacher.waitForURL(`${firstBase}/teacher/courses/DB101/outline`);
    assert.equal(await teacher.locator('main ol > li').count(), 4);
    assert.ok(await teacher.getByRole('status').filter({ hasText: '章节已删除' }).isVisible());
    await teacher.screenshot({ path: path.join(output, '03-after-delete.png'), fullPage: true });
    checks.push('Real teacher login, confirmation and deletion reduce DB101 from five chapters to four');
  } else {
    const first = await pageAt(firstBase, 'admin');
    const second = await pageAt(secondBase, 'T001');
    await second.goto(`${secondBase}/teacher/courses/DB101/outline`);
    assert.equal(await second.locator('main ol > li').count(), 5);
    await second.screenshot({ path: path.join(output, '04-new-copy-restored.png'), fullPage: true });
    checks.push('A second new copy restores all five DB101 chapters while the first deleted copy still runs');
    await first.reload({ waitUntil: 'networkidle' });
    assert.equal(new URL(first.url()).pathname, '/admin');
    assert.ok(await first.getByRole('button', { name: '退出登录', exact: true }).isVisible());
    const cookieNames = new Set((await context.cookies()).filter(cookie => cookie.name.startsWith('COURSE_FRESH_')).map(cookie => cookie.name));
    assert.equal(cookieNames.size, 2);
    checks.push('Two simultaneous copies keep independent logins in the same browser context');
    await first.screenshot({ path: path.join(output, '05-independent-admin-session.png'), fullPage: true });
  }
  assert.deepEqual(errors, []);
  await fs.writeFile(path.join(output, `${mode}-result.json`), JSON.stringify({ passed: true, checks, errors }, null, 2) + '\n');
  console.log(JSON.stringify({ passed: checks.length, failed: 0, checks }));
} finally { await browser.close(); }
