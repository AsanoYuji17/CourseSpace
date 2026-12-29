import assert from 'node:assert/strict';
import { mkdir, writeFile } from 'node:fs/promises';
import path from 'node:path';
import { createRequire } from 'node:module';
const require = createRequire(import.meta.url);
const { chromium } = require('../.tools/browser/node_modules/playwright');
const base = process.env.COURSE_BASE_URL;
assert.ok(base && process.env.COURSE_DEMO_PASSWORD, 'Run Test-Browser.ps1 -Navigation against its isolated catalog fixture.');
const output = path.resolve(process.env.COURSE_EVIDENCE_ROOT, 'refinement');
await mkdir(output, { recursive: true });
const browser = await chromium.launch({ channel: 'chrome', headless: true });
const checks = [], errors = [], externalRequests = [], dialogs = [], allowed = new Set(), expectedDialogs = new Map();
const contexts = [];
let failure;
const url = page => new URL(page.url());
const link = (page, name) => page.getByRole('link', { name, exact: true });
async function shot(page, name) { await page.screenshot({ path: path.join(output, `${name}.png`), fullPage: true }); }
async function go(page, route, status = 200) {
  if (status >= 400) allowed.add(status);
  try {
    const response = await page.goto(`${base}${route}`, { waitUntil: 'networkidle' });
    assert.equal(response.status(), status, route);
  } finally { allowed.delete(status); }
}
async function click(page, name) {
  await page.getByRole('button', { name, exact: true }).click();
  await page.waitForLoadState('networkidle');
}
async function follow(page, name) { await link(page, name).click(); await page.waitForLoadState('networkidle'); }
async function person(username = null) {
  const context = await browser.newContext({ viewport: { width: 1440, height: 1000 }, serviceWorkers: 'block' });
  contexts.push(context);
  await context.route('**/*', async route => {
    if (new URL(route.request().url()).origin === new URL(base).origin) await route.continue();
    else { externalRequests.push(route.request().url()); await route.abort(); }
  });
  const page = await context.newPage();
  page.on('pageerror', error => errors.push(error.message));
  page.on('console', message => {
    if (message.type() === 'error' && ![...allowed].some(code => message.text().includes(String(code)))) errors.push(message.text());
  });
  page.on('response', response => {
    if (response.status() >= 400 && !allowed.has(response.status())) errors.push(`${response.status()} ${new URL(response.url()).pathname}`);
  });
  page.on('dialog', async dialog => {
    const expected = expectedDialogs.get(page);
    dialogs.push({ type: dialog.type(), message: dialog.message(), expected: !!expected });
    if (!expected) { errors.push(`Unexpected ${dialog.type()} dialog`); await dialog.dismiss(); return; }
    expectedDialogs.delete(page);
    if (dialog.type() !== expected.type) errors.push(`Expected ${expected.type}, received ${dialog.type()}`);
    if (dialog.type() === 'confirm' && !dialog.message().includes('尚未保存')) errors.push('Missing unsaved-change explanation');
    if (expected.accept) await dialog.accept(); else await dialog.dismiss();
    expected.resolve();
  });
  await go(page, '/login');
  if (username) {
    await page.getByLabel('账号', { exact: true }).fill(username);
    await page.getByLabel('密码', { exact: true }).fill(process.env.COURSE_DEMO_PASSWORD);
    await click(page, '登录');
  }
  return page;
}
async function withDialog(page, action, accept, type = 'confirm') {
  let timer;
  const seen = new Promise((resolve, reject) => {
    timer = setTimeout(() => { expectedDialogs.delete(page); reject(new Error(`Expected ${type} did not appear`)); }, 10000);
    expectedDialogs.set(page, { resolve, accept, type });
  });
  try { await Promise.all([action(), seen]); } finally { clearTimeout(timer); expectedDialogs.delete(page); }
}
async function header(page, mobile = false) {
  assert.equal(await page.locator('.site-title').innerText(), '课程教学网站');
  assert.equal(await page.locator('.site-title').evaluate(el => el.tagName), 'SPAN');
  assert.equal(await link(page, '课程教学网站').count(), 0);
  assert.equal(await link(page, '全部课程与教学班').count(), 1);
  const catalog = link(page, '全部课程与教学班');
  assert.equal(await catalog.locator('..').getAttribute('class'), 'container secondary-navigation pb-3');
  assert.equal(await catalog.getAttribute('href'), '/courses');
  const rectangle = await catalog.boundingBox();
  const edge = await page.locator('.secondary-navigation').evaluate(el => el.getBoundingClientRect().right - parseFloat(getComputedStyle(el).paddingRight));
  assert.ok(Math.abs(rectangle.x + rectangle.width - edge) < 3, 'Catalog must align to the right edge');
  const nav = page.locator('.secondary-navigation > nav');
  if (await nav.count()) {
    const role = await nav.boundingBox();
    if (mobile) assert.ok(rectangle.y >= role.y + role.height, 'Mobile catalog wraps after role options');
    else assert.ok(Math.abs(rectangle.y - role.y) < 3, 'Desktop catalog shares the role navigation row');
    assert.equal(await catalog.evaluate(el => getComputedStyle(el).fontSize), await nav.locator('a').first().evaluate(el => getComputedStyle(el).fontSize));
  }
  assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth), 'No page overflow');
}
async function back(page, target, label) {
  assert.equal(await page.locator('.page-back').count(), 1);
  const control = page.locator('.page-back a').first();
  assert.equal(await control.getAttribute('href'), target);
  if (label) assert.equal(await control.innerText(), label);
  assert.ok((await control.getAttribute('class')).includes('btn-sm'));
  const title = await page.locator('h1').boundingBox(), button = await control.boundingBox();
  assert.ok(button.y >= title.y + title.height && Math.abs(button.x - title.x) < 3, 'Return control is below the title on its left');
}

try {
  const guest = await person(), teacher = await person('T001'), student = await person('S001'), admin = await person('admin');
  for (const [page, role, route] of [[guest, 'guest', '/login'], [teacher, 'teacher', '/teacher'], [student, 'student', '/student'], [admin, 'admin', '/admin/teachers']]) {
    await go(page, route); await header(page); await shot(page, `${role}-desktop`);
    await page.setViewportSize({ width: 390, height: 844 }); await header(page, true); await shot(page, `${role}-mobile`);
    await page.setViewportSize({ width: 1440, height: 1000 });
    checks.push(`${role}: static project name, shared second-row catalog, desktop and mobile right alignment`);
  }
  await follow(student, '全部课程与教学班');
  assert.equal(url(student).pathname, '/courses');
  assert.equal(await link(student, '全部课程与教学班').getAttribute('aria-current'), 'page');
  assert.equal(await student.locator('.role-navigation [aria-current]').count(), 0);
  checks.push('Catalog is the sole current item on /courses and works through a real click');

  const outline = '/teacher/courses/DB101/outline', chapter = '/teacher/courses/DB101/chapters/1';
  const roster = '/teacher/classes/DEMO_CLOSED/DB101/01', grade = `${roster}/students/S001/grade`;
  for (const [route, target, label, name] of [
    [outline, '/teacher/courses', '返回教学内容', 'teacher-outline'],
    [chapter, outline, '返回课程大纲', 'teacher-chapter'],
    [`${chapter}/edit`, outline, '返回课程大纲', 'teacher-edit'],
    ['/teacher/courses/DB101/chapters/new', outline, '返回课程大纲', 'teacher-publish'],
    [`${chapter}/delete`, outline, '返回课程大纲', 'teacher-delete'],
    [roster, '/teacher/classes', '返回我的教学班', 'teacher-roster'],
    [grade, roster, '返回名单', 'teacher-grade'],
  ]) {
    await go(teacher, route); await header(teacher); await back(teacher, target, label); await shot(teacher, name);
    await follow(teacher, label); assert.equal(url(teacher).pathname, target);
    checks.push(`${name}: one return below title, real click reaches its parent`);
  }
  await go(teacher, grade); await teacher.getByLabel('最终成绩', { exact: true }).fill('88'); await click(teacher, '核对成绩');
  await back(teacher, grade, '返回录入'); await shot(teacher, 'teacher-grade-confirm');
  await follow(teacher, '返回录入'); assert.equal(url(teacher).pathname, grade);
  await go(student, '/student/grades');
  assert.ok((await student.locator('tbody tr').filter({ hasText: 'DEMO_CLOSED' }).innerText()).includes('未录入'));
  checks.push('Grade confirmation returns to input; preview and return leave NULL grade unchanged');

  for (const [source, label] of [['classes', '返回选课教学班'], ['enrollments', '返回我的课程']]) {
    await go(student, `/student/${source}`);
    const row = student.locator('tbody tr').filter({ hasText: '数据库原理' }).first();
    await row.getByRole('link', { name: '查看大纲', exact: true }).click(); await student.waitForLoadState('networkidle');
    assert.equal(url(student).searchParams.get('from'), source); await back(student, `/student/${source}`, label);
    await student.locator('ol a').first().click(); await student.waitForLoadState('networkidle');
    assert.equal(url(student).searchParams.get('from'), source);
    await back(student, `/student/courses/DB101/outline?from=${source}`, '返回课程大纲');
    await shot(student, `student-${source}-chapter`);
    await follow(student, '返回课程大纲'); await follow(student, label);
    assert.equal(url(student).pathname, `/student/${source}`);
    checks.push(`Student ${source}: list → outline → chapter → outline → originating list`);
  }
  for (const [code, source] of [['DB101', 'enrollments'], ['JAVA101', 'classes']]) {
    await go(student, `/student/courses/${code}/outline`); await back(student, `/student/${source}`);
  }
  for (const from of ['https://example.invalid/', '//example.invalid', '/admin', 'javascript:alert(1)']) {
    await go(student, `/student/courses/DB101/outline?from=${encodeURIComponent(from)}`);
    await back(student, '/student/enrollments');
  }
  await go(student, '/student/courses/JAVA101/chapters/3?from=enrollments', 403);
  assert.ok(!(await student.content()).includes('public static void main'));
  checks.push('Direct outlines have safe defaults; invalid sources cannot redirect or grant chapter access');
  await go(student, '/student/enrollments/DEMO_OPEN/DB101/01/drop');
  await back(student, '/student/enrollments', '返回我的课程'); await follow(student, '返回我的课程');
  checks.push('Drop confirmation returns to My Courses without dropping enrollment');

  for (const [section, id, label] of [['teachers', 'T001', '教师'], ['students', 'S001', '学生'], ['courses', 'DB101', '课程'], ['terms', 'DEMO_OPEN', '学期'], ['classes', 'DEMO_OPEN/DB101/01', '教学班']]) {
    for (const suffix of ['new', `${id}/edit`, `${id}/delete`]) {
      await go(admin, `/admin/${section}/${suffix}`);
      await back(admin, `/admin/${section}`, `返回${label}列表`);
      assert.equal(await link(admin, '取消').count(), 0);
      await follow(admin, `返回${label}列表`); assert.equal(url(admin).pathname, `/admin/${section}`);
    }
    checks.push(`Admin ${section}: new, edit and delete return to their list without writes`);
  }

  await go(teacher, `${chapter}/edit`);
  const body = teacher.getByLabel('章节正文', { exact: true }), originalBody = await body.inputValue();
  await body.fill(`${originalBody}\n尚未保存的测试内容`); await shot(teacher, 'dirty-chapter-before-return');
  await withDialog(teacher, () => link(teacher, '返回课程大纲').click(), false);
  assert.equal(url(teacher).pathname, `${chapter}/edit`); assert.ok((await body.inputValue()).includes('尚未保存'));
  await withDialog(teacher, () => link(teacher, '返回课程大纲').click(), true); await teacher.waitForLoadState('networkidle');
  await go(teacher, `${chapter}/edit`); assert.equal(await body.inputValue(), originalBody);
  checks.push('Chapter return: cancel keeps input; accept abandons it without changing stored body');
  await body.fill(`${originalBody}\n导航离开测试`);
  await withDialog(teacher, () => link(teacher, '全部课程与教学班').click(), false);
  assert.equal(url(teacher).pathname, `${chapter}/edit`);
  await withDialog(teacher, () => teacher.getByRole('button', { name: '退出登录', exact: true }).click(), false);
  assert.ok(await teacher.getByRole('button', { name: '退出登录', exact: true }).isVisible());
  await withDialog(teacher, () => link(teacher, '教学内容').click(), true); await teacher.waitForLoadState('networkidle');
  assert.equal(url(teacher).pathname, '/teacher/courses');
  checks.push('Unsaved input protects catalog, role navigation and POST logout; cancel leaves session intact');
  await go(teacher, `${chapter}/edit`); await body.fill(`${originalBody}\n刷新前修改`);
  await withDialog(teacher, async () => {
    try { await teacher.reload({ waitUntil: 'domcontentloaded', timeout: 2000 }); }
    catch (error) {
      // Dismissing beforeunload intentionally prevents reload, so no navigation event follows.
      if (!error.message.includes('ERR_ABORTED') && error.name !== 'TimeoutError') throw error;
    }
  }, false, 'beforeunload');
  assert.ok((await body.inputValue()).includes('刷新前修改'));
  await withDialog(teacher, () => link(teacher, '返回课程大纲').click(), true); await teacher.waitForLoadState('networkidle');
  checks.push('Native refresh warning can cancel leaving and preserve the current edited body');
  await go(teacher, `${chapter}/edit`); await body.fill(`${originalBody}\n已保存的测试内容`); await click(teacher, '保存章节');
  assert.equal(url(teacher).pathname, outline); await go(teacher, chapter);
  assert.ok((await teacher.locator('.chapter-body').innerText()).includes('已保存的测试内容'));
  checks.push('Normal save does not prompt and persisted chapter content is readable');

  await go(admin, '/admin/teachers/T001/edit');
  const name = admin.getByLabel('姓名', { exact: true }), originalName = await name.inputValue();
  await name.fill('待放弃的姓名'); await withDialog(admin, () => link(admin, '返回教师列表').click(), false);
  assert.equal(await name.inputValue(), '待放弃的姓名');
  await name.fill(originalName); await follow(admin, '返回教师列表');
  assert.equal(url(admin).pathname, '/admin/teachers');
  checks.push('Admin edits warn; reverting to the original value removes the warning');
  await go(teacher, grade); await teacher.getByLabel('最终成绩', { exact: true }).fill('88');
  await withDialog(teacher, () => link(teacher, '返回名单').click(), false);
  assert.equal(await teacher.getByLabel('最终成绩', { exact: true }).inputValue(), '88');
  await withDialog(teacher, () => link(teacher, '返回名单').click(), true); await teacher.waitForLoadState('networkidle');
  assert.ok((await teacher.locator('tbody tr').filter({ hasText: 'S001' }).innerText()).includes('未录入'));
  checks.push('Unsaved grade return warns and leaves the stored grade unrecorded');

  await go(teacher, `${chapter}/edit`); await teacher.getByLabel('章节序号', { exact: true }).fill('0');
  await teacher.locator('form[data-unsaved-guard]').evaluate(form => { form.noValidate = true; });
  allowed.add(400); await click(teacher, '保存章节'); allowed.delete(400);
  assert.ok(await teacher.getByRole('alert').isVisible());
  await withDialog(teacher, () => link(teacher, '返回课程大纲').click(), true); await teacher.waitForLoadState('networkidle');
  checks.push('Rejected submissions preserve unsaved state and still prompt before abandoning input');

  for (const [page, route, name] of [[teacher, chapter, 'teacher-chapter-mobile'], [student, '/student/courses/DB101/chapters/1?from=classes', 'student-chapter-mobile'], [admin, '/admin/courses/DB101/edit', 'admin-edit-mobile']]) {
    await go(page, route); await page.setViewportSize({ width: 390, height: 844 }); await header(page, true);
    const button = page.locator('.page-back a').first(); await button.focus();
    assert.notEqual(await button.evaluate(el => getComputedStyle(el).outlineStyle), 'none');
    await shot(page, name); await page.setViewportSize({ width: 1440, height: 1000 });
    checks.push(`${name}: wrapped catalog, no overflow and visible return-button keyboard focus`);
  }
  await go(admin, '/admin/courses/DB101/edit'); await admin.getByLabel('课程简介', { exact: true }).fill('退出前未保存内容');
  await withDialog(admin, () => admin.getByRole('button', { name: '退出登录', exact: true }).click(), true);
  await admin.waitForLoadState('networkidle'); assert.equal(url(admin).pathname, '/login');
  checks.push('Accepting dirty-form logout performs the existing protected logout normally');
  assert.deepEqual(errors, []); assert.deepEqual(externalRequests, []);
} catch (error) { failure = error; throw error; }
finally {
  await writeFile(path.join(output, 'result.json'), JSON.stringify({ checkedAt: new Date().toISOString(), passed: checks.length, failed: failure ? 1 : 0, checks, errors, externalRequests, dialogs, error: failure?.message }, null, 2));
  for (const context of contexts) await context.close();
  await browser.close();
}
console.log(`Catalog/return/unsaved-form checks: ${checks.length} passed; failures 0.`);
