import assert from 'node:assert/strict';
import { mkdir, writeFile } from 'node:fs/promises';
import { createRequire } from 'node:module';
import { fileURLToPath } from 'node:url';
import path from 'node:path';

const require = createRequire(import.meta.url);
const { chromium } = require('../.tools/browser/node_modules/playwright');
const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const output = path.join(root, process.env.COURSE_EVIDENCE_ROOT || 'docs/evidence/final/regression', 'catalog');
await mkdir(output, { recursive: true });
const base = process.env.COURSE_BASE_URL || 'http://127.0.0.1:8080';
const browser = await chromium.launch({ channel: 'chrome', headless: true });
const errors = [];
const externalRequests = [];
const checks = [];
const expectedHttpErrors = [];
try {
  const context = await browser.newContext({ viewport: { width: 1440, height: 1000 }, serviceWorkers: 'block' });
  await context.route('**/*', async route => {
    const url = new URL(route.request().url());
    if (url.origin === new URL(base).origin) await route.continue();
    else { externalRequests.push(url.href); await route.abort(); }
  });
  const page = await context.newPage();
  page.on('console', message => { if (message.type() === 'error') errors.push(message.text()); });
  page.on('pageerror', error => errors.push(error.message));
  page.on('response', response => { if (response.status() >= 400) errors.push(`${response.status()} ${response.url()}`); });
  const response = await page.goto(`${base}/`, { waitUntil: 'networkidle' });
  assert.equal(response.status(), 200);
  assert.equal(new URL(page.url()).pathname, '/courses');
  assert.equal(await page.title(), '课程与教学班 · 课程教学网站');
  assert.equal(await page.locator('tbody tr').count(), 4);
  assert.ok((await page.locator('body').innerText()).includes('数据库原理'));
  const first = page.locator('tbody tr').first();
  assert.deepEqual(await first.locator('td').allTextContents().then(cells => cells.slice(2).map(t => t.trim())),
    ['01', '张老师', '2', '1', '1']);
  const body = await page.locator('body').innerText();
  for (const secret of ['演示学生甲', 'S001', '仅选课后可见', 'Demo@2026']) assert.ok(!body.includes(secret));
  assert.equal(await page.locator('table').evaluate(table => getComputedStyle(table).borderCollapse), 'collapse');
  await page.screenshot({ path: path.join(output, 'catalog-desktop.png'), fullPage: true });
  checks.push('desktop: redirect, Chinese catalog, 4 classes, counts, no private data, local CSS');

  await page.getByRole('link', { name: '全部课程与教学班', exact: true }).click();
  await page.waitForLoadState('networkidle');
  assert.equal(new URL(page.url()).pathname, '/courses');
  checks.push('navigation link: reloads course catalog');

  await page.setViewportSize({ width: 390, height: 844 });
  await page.reload({ waitUntil: 'networkidle' });
  assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth));
  await page.screenshot({ path: path.join(output, 'catalog-mobile.png'), fullPage: true });
  const region = page.getByRole('region', { name: '教学班列表' });
  await region.focus();
  await page.keyboard.press('End');
  await region.evaluate(element => { element.scrollLeft = element.scrollWidth; });
  assert.ok(await region.evaluate(element => element.scrollLeft > 0));
  await page.screenshot({ path: path.join(output, 'catalog-mobile-scrolled.png'), fullPage: true });
  checks.push('mobile: no page overflow; teaching-class table scrolls to remaining-seat columns');

  // Revisit with a fresh browser cache while every non-local HTTP request is blocked.
  await context.close();
  const isolated = await browser.newContext({ viewport: { width: 1440, height: 1000 }, serviceWorkers: 'block' });
  await isolated.route('**/*', async route => {
    if (new URL(route.request().url()).origin === new URL(base).origin) await route.continue();
    else { externalRequests.push(route.request().url()); await route.abort(); }
  });
  const fresh = await isolated.newPage();
  fresh.on('pageerror', error => errors.push(error.message));
  fresh.on('console', message => { if (message.type() === 'error') errors.push(message.text()); });
  await fresh.goto(base, { waitUntil: 'networkidle' });
  assert.equal(await fresh.locator('tbody tr').count(), 4);
  await fresh.screenshot({ path: path.join(output, 'catalog-local-assets.png'), fullPage: true });
  checks.push('fresh browser, external requests blocked: catalog and packaged styles work');

  for (const [state, url] of [['empty', process.env.COURSE_EMPTY_BASE_URL], ['error', process.env.COURSE_ERROR_BASE_URL]]) {
    if (!url) continue;
    const stateContext = await browser.newContext({ viewport: { width: 1280, height: 900 }, serviceWorkers: 'block' });
    await stateContext.route('**/*', async route => {
      if (new URL(route.request().url()).origin === new URL(url).origin) await route.continue();
      else { externalRequests.push(route.request().url()); await route.abort(); }
    });
    const statePage = await stateContext.newPage();
    statePage.on('pageerror', error => errors.push(error.message));
    statePage.on('console', message => {
      if (message.type() === 'error' && !(state === 'error' && message.text().includes('503'))) errors.push(message.text());
    });
    const stateResponse = await statePage.goto(`${url}/courses`, { waitUntil: 'networkidle' });
    if (state === 'empty') {
      assert.equal(stateResponse.status(), 200);
      assert.ok(await statePage.getByRole('status').isVisible());
      assert.equal(await statePage.locator('table').count(), 0);
      checks.push('real empty database: empty-state message, no table');
    } else {
      assert.equal(stateResponse.status(), 503);
      expectedHttpErrors.push(503);
      assert.ok(await statePage.getByRole('heading', { name: '暂时无法读取课程' }).isVisible());
      await statePage.getByRole('link', { name: '重新加载' }).click();
      await statePage.waitForLoadState('networkidle');
      assert.ok(await statePage.getByRole('heading', { name: '暂时无法读取课程' }).isVisible());
      checks.push('real database outage: helpful 503 page and working retry link (expected HTTP error)');
    }
    await statePage.screenshot({ path: path.join(output, `${state}-state.png`), fullPage: true });
    await stateContext.close();
  }
  assert.deepEqual(externalRequests, []);
  assert.deepEqual(errors, []);
  const result = { checkedAt: new Date().toISOString(), browser: await browser.version(), passed: checks.length,
    failed: 0, checks, consoleErrors: errors, expectedHttpErrors, externalRequests,
    limitation: 'Browser-side external network blocking; physical network disconnection is not performed.' };
  await writeFile(path.join(output, 'browser-result.json'), JSON.stringify(result, null, 2) + '\n');
  console.log(JSON.stringify(result, null, 2));
} finally {
  await browser.close();
}
