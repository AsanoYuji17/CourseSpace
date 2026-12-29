import assert from 'node:assert/strict';
import fs from 'node:fs/promises';
import path from 'node:path';
import { createRequire } from 'node:module';
const require = createRequire(import.meta.url);
const { chromium } = require('../.tools/browser/node_modules/playwright');
const base = process.env.COURSE_BASE_URL;
const failureBase = process.env.COURSE_ERROR_BASE_URL;
assert.ok(base && failureBase && process.env.COURSE_DEMO_PASSWORD, 'Run Test-Browser.ps1 -Navigation with isolated fixtures.');
const output = path.resolve(process.env.COURSE_EVIDENCE_ROOT, 'navigation');
await fs.mkdir(output, { recursive: true });
const browser = await chromium.launch({ channel: 'chrome', headless: true });
const errors = [], externalRequests = [], checks = [], allowed = new Set();
const result = { passed: false, checks, errors, externalRequests };
async function person(username = null) {
  const context = await browser.newContext({ viewport: { width: 1440, height: 1000 }, serviceWorkers: 'block' });
  await context.route('**/*', async route => {
    if ([new URL(base).origin, new URL(failureBase).origin].includes(new URL(route.request().url()).origin)) await route.continue();
    else { externalRequests.push(route.request().url()); await route.abort(); }
  });
  const page = await context.newPage();
  page.on('pageerror', error => errors.push(error.message));
  page.on('console', message => {
    if (message.type() === 'error' && ![...allowed].some(code => message.text().includes(`status of ${code}`))) errors.push(message.text());
  });
  page.on('response', response => { if (response.status() >= 400 && !allowed.has(response.status())) errors.push(`${response.status()} ${new URL(response.url()).pathname}`); });
  if (username) {
    await page.goto(`${base}/login`);
    await page.getByLabel('账号', { exact: true }).fill(username);
    await page.getByLabel('密码', { exact: true }).fill(process.env.COURSE_DEMO_PASSWORD);
    await page.getByRole('button', { name: '登录', exact: true }).click();
    await page.waitForLoadState('networkidle');
  }
  return { context, page, username, role: username === 'admin' ? '管理员' : username?.startsWith('T') ? '教师' : username ? '学生' : null };
}
async function shot(page, name) { await page.screenshot({ path: path.join(output, `${name}.png`), fullPage: true }); }
async function layout(who, active) {
  const page = who.page;
  await page.locator('header.site-header').waitFor({ state: 'visible' });
  assert.equal(await page.locator('header.site-header').count(), 1);
  assert.equal(await page.getByRole('link', { name: '全部课程与教学班', exact: true }).count(), 1);
  assert.equal(await page.getByRole('link', { name: '全部课程与教学班', exact: true }).getAttribute('href'), '/courses');
  assert.equal(await page.locator('.site-topbar a[href="/home"]').count(), 0);
  if (who.role === '教师' || who.role === '学生') {
    const nav = page.getByRole('navigation', { name: `${who.role}功能导航`, exact: true });
    assert.equal(await nav.count(), 1);
    assert.equal(await page.getByRole('link', { name: '个人主页', exact: true }).count(), 1);
    assert.equal(await page.getByRole('navigation', { name: who.role === '教师' ? '学生功能导航' : '教师功能导航', exact: true }).count(), 0);
    const box = await nav.boundingBox(), title = await page.locator('h1').boundingBox();
    assert.ok(box.y + box.height <= title.y, 'Role navigation must precede the page title');
    const current = nav.locator('[aria-current="page"]');
    if (active && active !== 'catalog') {
      assert.equal(await current.count(), 1);
      assert.equal(await current.innerText(), active);
      assert.notEqual(await current.evaluate(el => getComputedStyle(el).boxShadow), 'none');
      assert.ok(Number(await current.evaluate(el => getComputedStyle(el).fontWeight)) >= 600);
    } else assert.equal(await current.count(), 0);
  } else if (!who.role) assert.equal(await page.locator('.role-navigation,.admin-header-navigation').count(), 0);
  if (active === 'catalog') assert.equal(await page.getByRole('link', { name: '全部课程与教学班', exact: true }).getAttribute('aria-current'), 'page');
  assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth), 'Page must not overflow horizontally');
}
async function visit(who, route, active, name, status = 200) {
  if (status >= 400) allowed.add(status);
  try {
    const response = await who.page.goto(`${base}${route}`, { waitUntil: 'networkidle' });
    assert.equal(response.status(), status, route);
    await layout(who, active);
    await shot(who.page, name);
    checks.push(`${who.role || '匿名'} ${route}: ${status}, shared header and correct current navigation`);
  } finally { allowed.delete(status); }
}
async function submit(who, route, values, status) {
  allowed.add(status);
  try {
    const csrf = await who.page.locator('input[name=_csrf]').first().inputValue();
    const response = who.page.waitForResponse(r => new URL(r.url()).pathname === route && r.request().method() === 'POST');
    const navigation = who.page.waitForURL(`${base}${route}`, { waitUntil: 'networkidle' });
    await who.page.evaluate(({ route, fields }) => {
      const form = document.createElement('form'); form.method = 'post'; form.action = route;
      for (const [name, value] of Object.entries(fields)) { const input = document.createElement('input'); input.type = 'hidden'; input.name = name; input.value = value; form.append(input); }
      document.body.append(form); form.requestSubmit();
    }, { route, fields: { _csrf: csrf, ...values } });
    assert.equal((await response).status(), status);
    await navigation;
  } finally { allowed.delete(status); }
}
try {
  const guest = await person();
  await visit(guest, '/courses', 'catalog', 'guest-catalog');
  await visit(guest, '/login', null, 'guest-login');
  assert.equal(await guest.page.getByRole('link', { name: '查看课程与教学班', exact: true }).count(), 0);
  const teacher = await person('T001'), student = await person('S001'), admin = await person('admin');
  for (const who of [teacher, student]) {
    const route = who.role === '教师' ? '/teacher' : '/student';
    await visit(who, route, '个人主页', `${who.role}-home-desktop`);
    assert.equal(await who.page.title(), `${who.role}个人主页 · 课程教学网站`);
    assert.equal(await who.page.locator('h1').innerText(), `${who.role}个人主页`);
    assert.equal(await who.page.getByRole('region', { name: '个人信息', exact: true }).count(), 1);
    assert.ok((await who.page.locator('.profile-panel').innerText()).includes(who.username));
    await who.page.setViewportSize({ width: 390, height: 844 });
    await layout(who, '个人主页'); await shot(who.page, `${who.role}-home-mobile`);
    const rows = await who.page.locator('.identity-details dt,.identity-details dd').evaluateAll(nodes => nodes.map(n => n.getBoundingClientRect().y));
    for (let i = 1; i < rows.length; i++) assert.ok(rows[i] > rows[i - 1], 'Mobile identity fields must stack');
    await who.page.setViewportSize({ width: 1440, height: 1000 });
    await who.page.getByRole('link', { name: '全部课程与教学班', exact: true }).click();
    await who.page.waitForLoadState('networkidle'); await layout(who, 'catalog');
    await who.page.getByRole('link', { name: '个人主页', exact: true }).click();
    await who.page.waitForLoadState('networkidle'); assert.equal(new URL(who.page.url()).pathname, route);
    await who.page.keyboard.press('Tab');
    const home = who.page.getByRole('link', { name: '个人主页', exact: true }); await home.focus();
    assert.notEqual(await home.evaluate(el => getComputedStyle(el).outlineStyle), 'none');
    checks.push(`${who.role}: desktop/mobile profile, catalog and home navigation, visible keyboard focus`);
  }
  for (const [route, active, name] of [
    ['/teacher/courses', '教学内容', 'teacher-content'], ['/teacher/courses/DB101/outline', '教学内容', 'teacher-outline'],
    ['/teacher/courses/DB101/chapters/1', '教学内容', 'teacher-chapter'], ['/teacher/courses/DB101/chapters/new', '教学内容', 'teacher-publish'],
    ['/teacher/courses/DB101/chapters/1/edit', '教学内容', 'teacher-edit'], ['/teacher/courses/DB101/chapters/1/delete', '教学内容', 'teacher-delete'],
    ['/teacher/classes', '我的教学班', 'teacher-classes'], ['/teacher/classes/DEMO_CLOSED/DB101/01', '我的教学班', 'teacher-roster'],
    ['/teacher/classes/DEMO_CLOSED/DB101/01/students/S001/grade', '我的教学班', 'teacher-grade'],
  ]) await visit(teacher, route, active, name);
  await teacher.page.getByLabel('最终成绩', { exact: true }).fill('88'); await teacher.page.getByRole('button', { name: '核对成绩', exact: true }).click();
  await teacher.page.waitForLoadState('networkidle'); await layout(teacher, '我的教学班'); await shot(teacher.page, 'teacher-grade-confirm');
  checks.push('Teacher grade confirmation retains teaching-class navigation; preview only');
  await visit(teacher, '/student', null, 'teacher-cross-role-denied', 403);
  await visit(teacher, '/teacher/courses/JAVA101/chapters/new', '教学内容', 'teacher-content-denied', 403);
  for (const [route, active, name] of [
    ['/student/classes', '选课教学班', 'student-classes'], ['/student/enrollments', '我的课程', 'student-enrollments'],
    ['/student/grades', '我的成绩', 'student-grades'], ['/student/courses/DB101/outline', '我的课程', 'student-enrolled-outline'],
    ['/student/courses/JAVA101/outline', '选课教学班', 'student-unselected-outline'],
    ['/student/courses/DB101/chapters/1', '我的课程', 'student-chapter'],
    ['/student/enrollments/DEMO_OPEN/DB101/01/drop', '我的课程', 'student-drop'],
  ]) await visit(student, route, active, name);
  await visit(student, '/student/courses/JAVA101/chapters/3', '我的课程', 'student-content-denied', 403);
  await visit(student, '/admin', null, 'student-cross-role-denied', 403);
  await visit(student, '/student/classes', '选课教学班', 'student-before-rejection');
  await submit(student, '/student/classes/DEMO_OPEN/DB101/02/enroll', {}, 409);
  await layout(student, '选课教学班'); await shot(student.page, 'student-enrollment-rejected');
  checks.push('Real rejected enrollment response retains student navigation and catalog link');
  for (const [who, route, active, name] of [[teacher, '/teacher/classes', '我的教学班', 'teacher-classes-mobile'], [student, '/student/classes', '选课教学班', 'student-classes-mobile'], [student, '/student/grades', '我的成绩', 'student-grades-mobile']]) {
    await who.page.setViewportSize({ width: 390, height: 844 }); await visit(who, route, active, name);
  }
  await visit(admin, '/admin', null, 'admin-home'); await visit(admin, '/admin/classes', null, 'admin-classes');
  assert.equal(await admin.page.getByRole('link', { name: '管理员主页', exact: true }).count(), 1);
  const fixtureNames = [['/admin/teachers/T002/edit', 'T002', '<img src=x onerror=alert(1)>教师'], ['/admin/students/S002/edit', 'S002', '测试学生姓名较长用于检查手机换行与文本显示']];
  for (const [edit, username, name] of fixtureNames) {
    await admin.page.goto(`${base}${edit}`); await admin.page.getByLabel('姓名', { exact: true }).fill(name);
    await admin.page.getByRole('button', { name: '保存', exact: true }).click(); await admin.page.waitForLoadState('networkidle');
    const escaped = await person(username); await escaped.page.setViewportSize({ width: 390, height: 844 });
    await layout(escaped, '个人主页'); assert.ok((await escaped.page.locator('.account-name').innerText()).includes(name));
    assert.ok((await escaped.page.locator('dl').innerText()).includes(name)); assert.equal(await escaped.page.locator('.account-name img,dl img').count(), 0);
    await shot(escaped.page, `${username}-escaped-long-name`); await escaped.context.close();
    checks.push(`${username}: persisted fixture name is escaped and wraps without page overflow`);
  }
  allowed.add(503);
  assert.equal((await guest.page.goto(`${failureBase}/courses`, { waitUntil: 'networkidle' })).status(), 503);
  await layout(guest, 'catalog'); await shot(guest.page, 'database-unavailable'); allowed.delete(503);
  checks.push('Actual database-unavailable application renders shared catalog header and local styles');
  for (const who of [teacher, student, admin]) {
    await who.page.getByRole('button', { name: '退出登录', exact: true }).click(); await who.page.waitForLoadState('networkidle');
    assert.equal(new URL(who.page.url()).pathname, '/login'); assert.equal(await who.page.locator('.role-navigation,.admin-header-navigation').count(), 0);
    await who.context.close();
  }
  await guest.context.close();
  assert.deepEqual(errors, []); assert.deepEqual(externalRequests, []);
  result.passed = true;
} catch (error) { result.error = error.message; throw error; }
finally { await fs.writeFile(path.join(output, 'result.json'), JSON.stringify(result, null, 2)); await browser.close(); }
console.log(`Navigation/profile checks: ${checks.length} passed; unexpected console/page/HTTP errors 0.`);
