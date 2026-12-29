import assert from 'node:assert/strict';
import { mkdir, writeFile } from 'node:fs/promises';
import { createRequire } from 'node:module';
import { fileURLToPath } from 'node:url';
import path from 'node:path';

const require = createRequire(import.meta.url);
const { chromium } = require('../.tools/browser/node_modules/playwright');
const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const output = path.join(root, process.env.COURSE_EVIDENCE_ROOT || 'docs/evidence/final/regression', 'admin');
await mkdir(output, { recursive: true });
const base = process.env.COURSE_AUTH_BASE_URL;
assert.ok(base, 'Run Test-Browser.ps1: administrator writes must use its disposable database.');
const browser = await chromium.launch({ channel: 'chrome', headless: true });
const errors = [], expectedHttpErrors = [], externalRequests = [], checks = [];
const allowedErrors = new Set();
async function newContext() {
  const context = await browser.newContext({ viewport: { width: 1440, height: 1000 }, serviceWorkers: 'block' });
  await context.route('**/*', async route => {
    if (new URL(route.request().url()).origin === new URL(base).origin) await route.continue();
    else { externalRequests.push(route.request().url()); await route.abort(); }
  });
  const page = await context.newPage();
  page.on('pageerror', error => errors.push(error.message));
  page.on('dialog', async dialog => {
    if (dialog.type() === 'beforeunload') return dialog.accept();
    errors.push(`Unexpected dialog: ${dialog.message()}`); await dialog.dismiss();
  });
  page.on('response', response => {
    if (response.status() >= 400) {
      if (allowedErrors.has(response.status())) expectedHttpErrors.push({ status: response.status(), path: new URL(response.url()).pathname });
      else errors.push(`${response.status()} ${response.url()}`);
    }
  });
  page.on('console', message => {
    if (message.type() === 'error' && ![...allowedErrors].some(code => message.text().includes(String(code)))) errors.push(message.text());
  });
  return { context, page };
}
async function go(page, path) { await page.goto(`${base}${path}`, { waitUntil: 'networkidle' }); }
async function click(page, name) { await page.getByRole('button', { name, exact: true }).click(); await page.waitForLoadState('networkidle'); }
async function login(page, username, password) {
  await go(page, '/login'); await page.getByLabel('账号', { exact: true }).fill(username);
  await page.getByLabel('密码', { exact: true }).fill(password); await click(page, '登录');
}
async function screenshot(page, name) { await page.screenshot({ path: path.join(output, `${name}.png`), fullPage: true }); }
async function expectError(code, action) {
  allowedErrors.add(code);
  try { await action(); } finally { allowedErrors.delete(code); }
}
async function deleteRecord(page, path) { await go(page, `${path}/delete`); await click(page, '确认删除'); assert.ok(!new URL(page.url()).pathname.endsWith('/delete')); }

try {
  const { context, page } = await newContext();
  await login(page, 'admin', 'Demo@2026');
  assert.equal(new URL(page.url()).pathname, '/admin');
  for (const label of ['教师管理', '学生管理', '课程管理', '学期管理', '教学班管理']) assert.ok(await page.getByRole('link', { name: label, exact: true }).isVisible());
  await screenshot(page, 'admin-home');
  checks.push('administrator home links to all five maintenance areas');

  for (const [section, code, label, name] of [['teachers', 'BT01', '工号', '浏览器教师'], ['students', 'BS01', '学号', '浏览器学生']]) {
    await go(page, `/admin/${section}/new`);
    if (section === 'students') {
      await page.setViewportSize({ width: 390, height: 844 });
      assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth));
      await screenshot(page, 'person-form-mobile');
      await page.setViewportSize({ width: 1440, height: 1000 });
    }
    await page.getByLabel(label, { exact: true }).fill(code); await page.getByLabel('姓名', { exact: true }).fill(name);
    await page.getByLabel('初始密码', { exact: true }).fill('NewUser@2026'); await click(page, '保存');
    assert.equal(new URL(page.url()).pathname, `/admin/${section}`);
    assert.ok((await page.locator('tbody').innerText()).includes(code));
    await go(page, `/admin/${section}/${code}/edit`);
    assert.equal(await page.getByLabel(label, { exact: true }).isEditable(), false);
    await page.getByLabel('姓名', { exact: true }).fill(`${name}修改`); await click(page, '保存');
    assert.ok((await page.locator('tbody').innerText()).includes(`${name}修改`));
    await screenshot(page, `${section}-list`);
  }
  const teacher = await newContext(), student = await newContext();
  await login(teacher.page, 'BT01', 'NewUser@2026'); assert.equal(new URL(teacher.page.url()).pathname, '/teacher');
  await login(student.page, 'BS01', 'NewUser@2026'); assert.equal(new URL(student.page.url()).pathname, '/student');
  assert.ok((await teacher.page.locator('dl').innerText()).includes('浏览器教师修改'));
  assert.ok((await student.page.locator('dl').innerText()).includes('浏览器学生修改'));
  checks.push('teacher and student creation atomically creates usable accounts; names editable and identifiers read-only; mobile form fits');

  await go(page, '/admin/teachers/new');
  await page.getByLabel('工号', { exact: true }).fill('BT01'); await page.getByLabel('姓名', { exact: true }).fill('重复教师');
  await page.getByLabel('初始密码', { exact: true }).fill('NewUser@2026');
  await expectError(409, () => click(page, '保存'));
  assert.ok((await page.getByRole('alert').innerText()).includes('编号已存在'));
  assert.equal(await page.getByLabel('初始密码', { exact: true }).inputValue(), '');
  await screenshot(page, 'duplicate-account'); checks.push('duplicate global account rejected; password is not redisplayed');

  await go(page, '/admin/courses/new'); await page.getByLabel('课程代码', { exact: true }).fill('BC01');
  await page.getByLabel('课程名称', { exact: true }).fill('浏览器测试课程'); await page.getByLabel('课程简介', { exact: true }).fill('用于管理员维护的虚构课程。');
  await page.getByLabel('课程负责人', { exact: true }).selectOption('BT01'); await click(page, '保存');
  assert.equal(new URL(page.url()).pathname, '/admin/courses');
  await screenshot(page, 'courses-list');

  await go(page, '/admin/terms/new'); await page.getByLabel('学期代码', { exact: true }).fill('BTERM');
  await page.getByLabel('学期名称', { exact: true }).fill('浏览器测试学期');
  await page.getByLabel('选退课开始时间', { exact: true }).fill('2026-12-28T10:00:01');
  await page.getByLabel('选退课截止时间', { exact: true }).fill('2027-01-31T12:00:01');
  await screenshot(page, 'term-form'); await click(page, '保存'); assert.equal(new URL(page.url()).pathname, '/admin/terms');
  await go(page, '/admin/terms/BTERM/edit'); await page.getByLabel('选退课截止时间', { exact: true }).fill('2026-12-27T10:00:01');
  await expectError(400, () => click(page, '保存')); assert.ok((await page.getByRole('alert').innerText()).includes('必须早于'));
  await screenshot(page, 'term-window-error'); checks.push('course creation and semester-wide second-precision time settings; invalid window rejected');

  await go(page, '/admin/classes/new'); await page.getByLabel('学期', { exact: true }).selectOption('BTERM');
  await page.getByLabel('课程', { exact: true }).selectOption('BC01'); await page.getByLabel('班号', { exact: true }).fill('01');
  await page.getByLabel('授课教师', { exact: true }).selectOption('BT01'); await page.getByLabel('容量', { exact: true }).fill('2');
  await screenshot(page, 'class-form'); await click(page, '保存'); assert.equal(new URL(page.url()).pathname, '/admin/classes');
  await go(page, '/admin/classes/BTERM/BC01/01/edit'); await page.getByLabel('授课教师', { exact: true }).selectOption('T002');
  await page.getByLabel('容量', { exact: true }).fill('3'); await click(page, '保存');
  const row = page.locator('tbody tr').filter({ hasText: 'BTERM' }).filter({ hasText: 'BC01' });
  assert.equal(await row.count(), 1); assert.ok((await row.innerText()).includes('李老师'));
  assert.deepEqual((await row.locator('td').allTextContents()).slice(4, 7), ['3', '0', '3']);
  await screenshot(page, 'classes-list');
  await go(page, '/courses'); assert.ok((await page.locator('tbody').innerText()).includes('浏览器测试课程'));
  checks.push('teaching class creation, teacher and capacity updates, correct counts and public catalog refresh');

  await go(page, '/admin/courses/BC01/edit'); await page.getByLabel('课程负责人', { exact: true }).selectOption('T001'); await click(page, '保存');
  await go(page, '/admin/classes'); assert.ok((await page.locator('tbody tr').filter({ hasText: 'BC01' }).innerText()).includes('李老师'));
  await go(page, '/admin/courses/BC01/delete'); await expectError(409, () => click(page, '确认删除'));
  assert.ok((await page.getByRole('alert').innerText()).includes('仍被引用')); await screenshot(page, 'referenced-delete');
  checks.push('changing course owner preserves class teacher; referenced course deletion is refused');

  await go(page, '/admin/classes/DEMO_CLOSED/DB101/01/edit'); await page.getByLabel('容量', { exact: true }).fill('2');
  await expectError(400, () => click(page, '保存')); assert.ok((await page.getByRole('alert').innerText()).includes('不能小于当前已选人数'));
  await screenshot(page, 'capacity-error'); checks.push('capacity cannot fall below the three existing enrollments');

  await deleteRecord(page, '/admin/classes/BTERM/BC01/01'); await deleteRecord(page, '/admin/courses/BC01');
  await deleteRecord(page, '/admin/terms/BTERM'); await deleteRecord(page, '/admin/teachers/BT01'); await deleteRecord(page, '/admin/students/BS01');
  for (const user of [teacher, student]) {
    await user.page.reload({ waitUntil: 'networkidle' }); assert.equal(new URL(user.page.url()).pathname, '/login');
    assert.equal(await user.page.getByRole('status').innerText(), '登录状态已失效，请重新登录。');
  }
  await screenshot(student.page, 'deleted-account-session');
  checks.push('unreferenced records delete in dependency order; deleted person accounts lose their existing sessions');

  await login(student.page, 'S001', 'Demo@2026');
  assert.equal(await student.page.getByRole('link', { name: '教学班管理', exact: true }).count(), 0);
  await expectError(403, () => go(student.page, '/admin/classes'));
  assert.ok(await student.page.getByRole('heading', { name: '无法访问此页面', exact: true }).isVisible());
  await screenshot(student.page, 'non-admin-denied');
  checks.push('student sees no maintenance navigation and direct administrator URL is forbidden');

  assert.deepEqual(errors, []); assert.deepEqual(externalRequests, []);
  const result = { checkedAt: new Date().toISOString(), browser: await browser.version(), passed: checks.length, failed: 0,
    checks, unexpectedConsoleErrors: errors, expectedHttpErrors, externalRequests, fixture: 'exclusive temporary SQL Server database; demo data unchanged' };
  await writeFile(path.join(output, 'admin-browser-result.json'), JSON.stringify(result, null, 2) + '\n');
  console.log(JSON.stringify(result, null, 2));
} finally { await browser.close(); }
